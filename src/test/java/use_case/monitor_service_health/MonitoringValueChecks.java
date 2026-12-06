package use_case.monitor_service_health;

import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.MonitoringTarget;
import entity.Service;
import entity.ServiceHealth;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static entity.HealthCheckResult.Outcome.PASS;
import static entity.HealthCheckResult.Outcome.FAIL;
import static support.Checks.check;
import static support.Checks.expect;
import static support.TestData.at;
import static support.TestData.failure;
import static support.TestData.observation;
import static support.TestData.service;

/** Value and history-range contracts used by monitoring callers and test stores. */
public final class MonitoringValueChecks {
    public static void main(String[] args) {
        keepsSingleEventEvaluationConsistent();
        copiesEvaluationEvents();
        validatesAndCopiesStartResults();
        validatesInclusiveHistoryRanges();
        rejectsInvalidFailureEvidence();
        System.out.println("MonitoringValueChecks passed");
    }

    private static void keepsSingleEventEvaluationConsistent() {
        UUID serviceId = UUID.randomUUID();
        ServiceHealth health = ServiceHealth.unobserved(serviceId);
        HealthEvaluation empty = new HealthEvaluation(health, null, List.of());
        check(empty.getHealth() == health && empty.getFailureEvent().isEmpty()
                && empty.getFailureEvents().isEmpty(), "No current event means no historical events");
        FailureEvent event = failure(serviceId, at(1));
        HealthEvaluation single = new HealthEvaluation(health, event, List.of(event));
        check(single.getFailureEvent().orElseThrow() == event
                && single.getFailureEvents().equals(List.of(event)), "The single event appears in both accessors");
        expect(UnsupportedOperationException.class, () -> single.getFailureEvents().clear(),
                "Callers cannot mutate the evaluation's events");
        expect(NullPointerException.class, () -> new HealthEvaluation(null, event, List.of(event)), "Health is required");
    }

    private static void rejectsInvalidFailureEvidence() {
        UUID serviceId = UUID.randomUUID();
        HealthCheckResult failed = observation(serviceId, at(1), FAIL);
        expect(IllegalArgumentException.class,
                () -> new FailureEvent(UUID.randomUUID(), serviceId, at(1), List.of()),
                "An event without failed evidence must be rejected");
        expect(IllegalArgumentException.class,
                () -> new FailureEvent(UUID.randomUUID(), UUID.randomUUID(), at(1), List.of(failed)),
                "Evidence must belong to the event's service");
        expect(IllegalArgumentException.class,
                () -> new FailureEvent(UUID.randomUUID(), serviceId, at(1),
                        List.of(observation(serviceId, at(1), PASS))), "Passing checks cannot support a failure");
        expect(IllegalArgumentException.class,
                () -> new FailureEvent(UUID.randomUUID(), serviceId, at(0), List.of(failed)),
                "Evidence cannot occur after the event");
        expect(IllegalArgumentException.class,
                () -> new FailureEvent(UUID.randomUUID(), serviceId, at(1), List.of(failed, failed)),
                "Duplicate evidence cannot inflate the number of failures");
        List<HealthCheckResult> evidence = new ArrayList<>(List.of(failed));
        FailureEvent event = new FailureEvent(UUID.randomUUID(), serviceId, at(1), evidence);
        evidence.clear();
        check(event.getServiceId().equals(serviceId) && event.getTimestamp().equals(at(1)),
                "The event retains the service and threshold-crossing time associated with its evidence");
        check(event.getEvidence().equals(List.of(failed)), "The event retains a snapshot of valid evidence");
        expect(UnsupportedOperationException.class, () -> event.getEvidence().clear(),
                "Callers cannot mutate retained failure evidence");
    }

    private static void copiesEvaluationEvents() {
        UUID serviceId = UUID.randomUUID();
        FailureEvent event = failure(serviceId, at(1));
        List<FailureEvent> events = new ArrayList<>(List.of(event));
        HealthEvaluation evaluation = new HealthEvaluation(ServiceHealth.unobserved(serviceId), null, events);
        events.clear();
        check(evaluation.getFailureEvent().isEmpty() && evaluation.getFailureEvents().equals(List.of(event)),
                "Recovered health may retain historical crossings, copied from the supplied list");
        expect(NullPointerException.class,
                () -> new HealthEvaluation(ServiceHealth.unobserved(serviceId), null, null), "Events are required");
    }

    private static void validatesAndCopiesStartResults() {
        Service service = service(UUID.randomUUID(), UUID.randomUUID(), "API", MonitoringTarget.docker("api"));
        MonitoringStartResult.Failure failed = new MonitoringStartResult.Failure(service, "Scheduler unavailable");
        List<Service> started = new ArrayList<>(List.of(service));
        List<MonitoringStartResult.Failure> failures = new ArrayList<>(List.of(failed));
        MonitoringStartResult result = new MonitoringStartResult(started, 2, failures);
        started.clear();
        failures.clear();
        check(result.getStartedServices().equals(List.of(service)) && result.getAlreadyRunningCount() == 2
                && result.getFailedCount() == 1 && result.getFailures().equals(List.of(failed)),
                "A batch result keeps its own counts and lists after caller mutations");
        check(failed.getService() == service && failed.getReason().equals("Scheduler unavailable"),
                "A failed start identifies the target and reason");
        expect(IllegalArgumentException.class, () -> new MonitoringStartResult(List.of(), -1, List.of()),
                "An already-running count cannot be negative");
        expect(UnsupportedOperationException.class, () -> result.getStartedServices().clear(),
                "Started services are immutable");
        expect(UnsupportedOperationException.class, () -> result.getFailures().clear(), "Failures are immutable");
        expect(NullPointerException.class, () -> new MonitoringStartResult.Failure(null, "Failure"),
                "A failed start requires its service");
        expect(NullPointerException.class, () -> new MonitoringStartResult.Failure(service, null),
                "A failed start requires its explanation");
    }

    private static void validatesInclusiveHistoryRanges() {
        UUID serviceId = UUID.randomUUID();
        TestObservationStore store = new TestObservationStore();
        List<HealthCheckResult> observations = List.of(observation(serviceId, at(1), PASS),
                observation(serviceId, at(2), PASS), observation(serviceId, at(3), PASS));
        observations.forEach(store::save);
        store.save(observation(UUID.randomUUID(), at(2), PASS));
        check(store.findByServiceIdBetween(serviceId, at(1), at(2)).equals(observations.subList(0, 2)),
                "The default range includes both boundaries and isolates the selected service");
        check(store.findByServiceIdBetween(serviceId, at(2), at(2)).equals(List.of(observations.get(1))),
                "Equal boundaries select exactly that timestamp");
        check(store.findByServiceIdBetween(serviceId, at(4), at(5)).isEmpty(), "An empty range has no matches");
        expect(IllegalArgumentException.class, () -> store.findByServiceIdBetween(serviceId, at(3), at(1)),
                "A reversed range must be rejected");
        expect(NullPointerException.class, () -> store.findByServiceIdBetween(null, at(1), at(3)),
                "A range requires a service ID");
        expect(NullPointerException.class, () -> store.findByServiceIdBetween(serviceId, null, at(3)),
                "A range requires its earliest timestamp");
        expect(NullPointerException.class, () -> store.findByServiceIdBetween(serviceId, at(1), null),
                "A range requires its latest timestamp");
        expect(UnsupportedOperationException.class,
                () -> store.findByServiceIdBetween(serviceId, at(1), at(3)).clear(), "Range results are immutable");
    }
}
