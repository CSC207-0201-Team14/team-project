package use_case.monitor_service_health;

import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

/** Incremental evaluation must preserve replay semantics, including missed events and fallback cases. */
public final class IncrementalMonitoringChecks {
    private static final Instant TIME = Instant.parse("2026-11-29T12:00:00Z");

    public static void main(String[] args) {
        for (int failure = 1; failure <= 4; failure++) {
            for (int recovery = 1; recovery <= 4; recovery++) {
                matchesReplay(failure, recovery);
            }
        }
        retriesMissedHistoryAndReplaysOnRestart();
        replaysPolicyChangesAndOutOfOrderWrites();
        System.out.println("IncrementalMonitoringChecks passed");
    }

    private static void matchesReplay(int failure, int recovery) {
        Service service = service(UUID.randomUUID(), failure, recovery);
        Histories store = new Histories();
        MonitoringHistory history = new MonitoringHistory();
        HealthStateEvaluator evaluator = new HealthStateEvaluator();
        List<FailureEvent> incrementalEvents = new ArrayList<>();
        Random random = new Random(741);
        for (int i = 0; i < 300; i++) {
            HealthCheckResult result = result(service, i, TIME.plusSeconds(i),
                    HealthCheckResult.Outcome.values()[random.nextInt(3)]);
            store.save(result);
            HealthEvaluation incremental = history.evaluate(service, result, store);
            incrementalEvents.addAll(incremental.getFailureEvents());
            HealthEvaluation replay = evaluator.evaluate(service, store.results);
            same(incremental, replay);
            require(eventIds(incrementalEvents).equals(eventIds(replay.getFailureEvents())),
                    "Every crossing is emitted once, with the same deterministic ID as a replay");
        }
        require(store.fullReads == 1, "Normal polling loads full history only once");
        require(store.largestRange <= 2, "Incremental polling reads only the boundary and new observation");
    }

    private static void retriesMissedHistoryAndReplaysOnRestart() {
        Service service = service(UUID.randomUUID(), 2, 2);
        Histories store = new Histories();
        MonitoringHistory history = new MonitoringHistory();
        List<FailureEvent> delivered = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            HealthCheckResult result = result(service, i, TIME.plusSeconds(i), i < 2
                    ? HealthCheckResult.Outcome.FAIL : HealthCheckResult.Outcome.PASS);
            store.save(result);
            store.fail = i > 0 && i < 4;
            try {
                delivered.addAll(history.evaluate(service, result, store).getFailureEvents());
                require(!store.fail, "Expected the injected read failure");
            } catch (ObservationStoreException expected) {
                require(store.fail, "Only injected failures are expected");
            }
        }
        require(delivered.size() == 1 && delivered.get(0).getTimestamp().equals(TIME.plusSeconds(1)),
                "A read gap preserves the original crossing even after recovery");
        HealthEvaluation restarted = new MonitoringHistory().evaluate(service, store.results.get(4), store);
        require(eventIds(restarted.getFailureEvents()).equals(eventIds(delivered)),
                "Restart replays the same event for idempotent delivery");
    }

    private static void replaysPolicyChangesAndOutOfOrderWrites() {
        Service service = service(UUID.randomUUID(), 3, 2);
        Histories store = new Histories();
        MonitoringHistory history = new MonitoringHistory();
        HealthCheckResult a = result(service, 20, TIME, HealthCheckResult.Outcome.FAIL);
        HealthCheckResult b = result(service, 30, TIME, HealthCheckResult.Outcome.FAIL);
        store.save(a);
        history.evaluate(service, a, store);
        store.save(b);
        same(history.evaluate(service, b, store), new HealthStateEvaluator().evaluate(service, store.results));
        HealthCheckResult earlierTie = result(service, 10, TIME, HealthCheckResult.Outcome.PASS);
        store.save(earlierTie);
        same(history.evaluate(service, earlierTie, store), new HealthStateEvaluator().evaluate(service, store.results));
        require(store.fullReads == 2, "An earlier UUID at the same timestamp triggers a full replay");
        Service changed = service(service.getId(), 2, 1);
        HealthCheckResult next = result(changed, 40, TIME.plusSeconds(1), HealthCheckResult.Outcome.FAIL);
        store.save(next);
        same(history.evaluate(changed, next, store), new HealthStateEvaluator().evaluate(changed, store.results));
        require(store.fullReads == 3, "Changed thresholds trigger a full replay");
        HealthCheckResult older = result(changed, 50, TIME.minusSeconds(1), HealthCheckResult.Outcome.MONITORING_ERROR);
        store.save(older);
        same(history.evaluate(changed, older, store), new HealthStateEvaluator().evaluate(changed, store.results));
        require(store.fullReads == 4, "Clock rollback triggers a full replay");
        HealthCheckResult missed = result(changed, 60, TIME.minusSeconds(2), HealthCheckResult.Outcome.FAIL);
        store.save(missed);
        store.fail = true;
        try {
            history.evaluate(changed, missed, store);
            throw new AssertionError("Expected failed replay");
        } catch (ObservationStoreException expected) {
            // A failed rebuild must not let the next call resume from the now-invalid checkpoint.
        }
        store.fail = false;
        HealthCheckResult resumed = result(changed, 70, TIME.plusSeconds(2), HealthCheckResult.Outcome.PASS);
        store.save(resumed);
        HealthEvaluation actual = history.evaluate(changed, resumed, store);
        HealthEvaluation replay = new HealthStateEvaluator().evaluate(changed, store.results);
        same(actual, replay);
        require(eventIds(actual.getFailureEvents()).equals(eventIds(replay.getFailureEvents())),
                "A failed rollback rebuild must retry the full replay, including older events");
    }

    private static Service service(UUID id, int failure, int recovery) {
        return new Service(id, UUID.randomUUID(), "API", MonitoringTarget.http(URI.create("http://localhost/health")),
                new MonitoringPolicy(Duration.ofSeconds(2), Duration.ofSeconds(1), failure, recovery));
    }

    private static HealthCheckResult result(Service service, int id, Instant at, HealthCheckResult.Outcome outcome) {
        return new HealthCheckResult(new UUID(0, id), service.getId(), at, outcome, OptionalLong.of(1), outcome.name());
    }

    private static List<UUID> eventIds(List<FailureEvent> events) {
        return events.stream().map(FailureEvent::getId).collect(Collectors.toList());
    }

    private static void same(HealthEvaluation actual, HealthEvaluation expected) {
        require(actual.getHealth().getStatus() == expected.getHealth().getStatus(), "Health must match full replay");
        require(actual.getHealth().getLatestResult().equals(expected.getHealth().getLatestResult()),
                "The latest observation must match full replay");
        require(actual.getFailureEvent().map(FailureEvent::getId)
                        .equals(expected.getFailureEvent().map(FailureEvent::getId)),
                "Current failure episode must match full replay");
        if (actual.getFailureEvent().isPresent()) {
            require(actual.getFailureEvent().get().getEvidence().equals(expected.getFailureEvent().get().getEvidence()),
                    "The original threshold evidence must match full replay");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class Histories implements ObservationStore {
        private final List<HealthCheckResult> results = new ArrayList<>();
        private boolean fail;
        private int fullReads;
        private int largestRange;

        @Override public void save(HealthCheckResult result) { results.add(result); }

        @Override public List<HealthCheckResult> findByServiceId(UUID id) {
            fullReads++;
            return select(id, Instant.MIN, Instant.MAX);
        }

        @Override public List<HealthCheckResult> findByServiceIdBetween(UUID id, Instant earliest, Instant latest) {
            List<HealthCheckResult> found = select(id, earliest, latest);
            largestRange = Math.max(largestRange, found.size());
            return found;
        }

        private List<HealthCheckResult> select(UUID id, Instant earliest, Instant latest) {
            if (fail) {
                throw new ObservationStoreException("Simulated history failure", null);
            }
            return results.stream().filter(result -> result.getServiceId().equals(id)
                            && !result.getTimestamp().isBefore(earliest) && !result.getTimestamp().isAfter(latest))
                    .sorted(HealthStateEvaluator.CHRONOLOGICAL).collect(Collectors.toList());
        }
    }
}
