package use_case.monitor_service_health;

import entity.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MonitoringSessionInteractor
        implements MonitoringSessionInputBoundary {

    private final MonitoringInputBoundary monitoring;
    private final MonitoringScheduler scheduler;
    private final MonitoringOutputBoundary output;

    private final Map<UUID, ActiveMonitoring> sessions = new HashMap<>();

    public MonitoringSessionInteractor(
            MonitoringInputBoundary monitoring,
            MonitoringScheduler scheduler,
            MonitoringOutputBoundary output
    ) {
        this.monitoring = Objects.requireNonNull(monitoring, "monitoring");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.output = Objects.requireNonNull(output, "output");
    }

    @Override
    public synchronized void startMonitoring(Service service) {
        Objects.requireNonNull(service, "service");

        if (sessions.containsKey(service.getId())) {
            return;
        }

        try {
            schedule(service);
        } catch (RuntimeException exception) {
            output.presentError("Could not start monitoring: " + MonitoringErrors.describe(exception));
        }
    }

    @Override
    public synchronized MonitoringStartResult startAll(List<Service> services) {
        List<Service> requested = List.copyOf(services);
        List<Service> started = new ArrayList<>();
        int alreadyRunning = 0;
        List<MonitoringStartResult.Failure> failures = new ArrayList<>();
        for (Service service : requested) {
            if (sessions.containsKey(service.getId())) {
                alreadyRunning++;
                continue;
            }
            try {
                schedule(service);
                started.add(service);
            } catch (RuntimeException exception) {
                failures.add(new MonitoringStartResult.Failure(service, MonitoringErrors.describe(exception)));
            }
        }
        MonitoringStartResult result = new MonitoringStartResult(started, alreadyRunning, failures);
        output.presentStartResult(result);
        return result;
    }

    private void schedule(Service service) {
        AtomicBoolean active = new AtomicBoolean(true);
        try {
            MonitoringTask task = scheduler.schedule(
                    () -> checkSafely(service, active),
                    service.getMonitoringPolicy().getCheckInterval()
            );
            sessions.put(service.getId(), new ActiveMonitoring(active, task));
        } catch (RuntimeException exception) {
            active.set(false);
            throw exception;
        }
    }

    @Override
    public synchronized void stopMonitoring(UUID serviceId) {
        Objects.requireNonNull(serviceId, "serviceId");

        ActiveMonitoring session = sessions.remove(serviceId);

        if (session != null) {
            session.cancel();
        }
    }

    @Override
    public synchronized void stopAll() {
        for (ActiveMonitoring session : sessions.values()) {
            session.cancel();
        }

        sessions.clear();
    }

    @Override
    public synchronized boolean isMonitoring(UUID serviceId) {
        Objects.requireNonNull(serviceId, "serviceId");
        return sessions.containsKey(serviceId);
    }

    private void checkSafely(Service service, AtomicBoolean active) {
        if (!active.get()) {
            return;
        }

        try {
            monitoring.checkOnce(service);
        } catch (RuntimeException exception) {
            // Last-resort guard for alternative MonitoringInputBoundary implementations or a failing
            // output adapter. MonitoringInteractor normally reports check failures itself.
            output.presentError(
                    "Monitoring check failed: " + MonitoringErrors.describe(exception)
            );
        }
    }

    private static final class ActiveMonitoring {

        private final AtomicBoolean active;
        private final MonitoringTask task;

        private ActiveMonitoring(
                AtomicBoolean active,
                MonitoringTask task
        ) {
            this.active = active;
            this.task = task;
        }

        private void cancel() {
            active.set(false);
            task.cancel();
        }
    }
}
