package use_case.monitor_service_health;

import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;

public final class MonitoringInteractor implements MonitoringInputBoundary {

    private final HealthChecker checker;
    private final ObservationStore store;
    private final MonitoringOutputBoundary output;
    private final FailureEventListener listener;
    private final MonitoringHistory history = new MonitoringHistory();

    private final Map<UUID, FailureEvent> pending = new LinkedHashMap<>();
    private final Set<UUID> confirmed = new HashSet<>();

    public MonitoringInteractor(
            HealthChecker checker,
            ObservationStore store,
            MonitoringOutputBoundary output,
            FailureEventListener listener
    ) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.store = Objects.requireNonNull(store, "store");
        this.output = Objects.requireNonNull(output, "output");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public synchronized void checkOnce(Service service) {
        Objects.requireNonNull(service, "service");

        try {
            checkAndPresent(service);
        } catch (RuntimeException exception) {
            output.presentError("Check could not complete: " + MonitoringErrors.describe(exception));
        }
    }

    /** Both one-off and scheduled checks report failures through the use case's output boundary. */
    private void checkAndPresent(Service service) {

        retryPendingFailures();

        HealthCheckResult result = checker.check(service);

        try {
            store.save(result);
        } catch (ObservationStoreException exception) {
            output.presentError(
                    "Could not save health check result: " + MonitoringErrors.describe(exception)
            );
            return;
        }

        output.presentCheckResult(result);

        HealthEvaluation evaluation;

        try {
            evaluation = history.evaluate(service, result, store);
        } catch (ObservationStoreException exception) {
            output.presentError(
                    "Could not read health check history: " + MonitoringErrors.describe(exception)
            );
            return;
        }

        evaluation.getFailureEvents().forEach(this::enqueueFailure);
        output.presentHealth(evaluation.getHealth());
    }

    private void retryPendingFailures() {
        pending.values().removeIf(this::tryDeliver);
    }

    private void enqueueFailure(FailureEvent event) {
        if (confirmed.contains(event.getId())
                || pending.containsKey(event.getId())) {
            return;
        }

        pending.put(event.getId(), event);

        if (tryDeliver(event)) {
            pending.remove(event.getId());
        }
    }

    private boolean tryDeliver(FailureEvent event) {
        try {
            boolean acknowledged = listener.deliver(event);

            if (acknowledged) {
                confirmed.add(event.getId());
            }

            return acknowledged;
        } catch (RuntimeException exception) {
            output.presentError(
                    "Could not deliver failure event "
                            + event.getId()
                            + ": "
                            + MonitoringErrors.describe(exception)
            );
            return false;
        }
    }
}
