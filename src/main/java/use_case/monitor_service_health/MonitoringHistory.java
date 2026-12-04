package use_case.monitor_service_health;

import entity.HealthCheckResult;
import entity.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Replays history once per service/threshold policy, then evaluates only appended observations.
 * The interactor serializes access. A failed read leaves the checkpoint unchanged, so later checks
 * still recover every missed crossing. Old or reordered writes and policy changes trigger a replay;
 * once a replay is required, an older checkpoint cannot be reused even if that rebuild fails.
 */
final class MonitoringHistory {
    private final Map<UUID, Checkpoint> checkpoints = new HashMap<>();

    HealthEvaluation evaluate(Service service, HealthCheckResult saved, ObservationStore store) {
        Checkpoint previous = checkpoints.get(service.getId());
        HealthCheckResult latest = previous == null ? null : previous.state.latest();
        boolean replay = previous == null || !previous.matches(service) || latest == null
                || HealthStateEvaluator.CHRONOLOGICAL.compare(saved, latest) <= 0;
        HealthStateEvaluator.Accumulator next;
        List<HealthCheckResult> batch;
        if (replay) {
            checkpoints.remove(service.getId());
            batch = store.findByServiceId(service.getId());
            next = new HealthStateEvaluator.Accumulator();
        } else {
            // Include the timestamp boundary, then compare UUIDs to handle equally timed observations.
            batch = store.findByServiceIdBetween(service.getId(), latest.getTimestamp(), Instant.MAX).stream()
                    .filter(result -> HealthStateEvaluator.CHRONOLOGICAL.compare(result, latest) > 0)
                    .collect(Collectors.toList());
            next = new HealthStateEvaluator.Accumulator(previous.state);
        }
        HealthEvaluation evaluation = next.append(service, batch);
        checkpoints.put(service.getId(), new Checkpoint(service, next));
        return evaluation;
    }

    private static final class Checkpoint {
        private final int failureThreshold;
        private final int recoveryThreshold;
        private final HealthStateEvaluator.Accumulator state;

        Checkpoint(Service service, HealthStateEvaluator.Accumulator state) {
            failureThreshold = service.getMonitoringPolicy().getFailureThreshold();
            recoveryThreshold = service.getMonitoringPolicy().getRecoveryThreshold();
            this.state = state;
        }

        boolean matches(Service service) {
            return failureThreshold == service.getMonitoringPolicy().getFailureThreshold()
                    && recoveryThreshold == service.getMonitoringPolicy().getRecoveryThreshold();
        }
    }
}
