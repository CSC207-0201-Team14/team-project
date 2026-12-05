package use_case.monitor_service_health;

import entity.Service;

import java.util.List;
import java.util.Objects;

/** Outcome of starting a saved system's services. */
public final class MonitoringStartResult {
    private final List<Service> startedServices;
    private final int alreadyRunningCount;
    private final List<Failure> failures;

    public MonitoringStartResult(List<Service> startedServices, int alreadyRunningCount, List<Failure> failures) {
        this.startedServices = List.copyOf(startedServices);
        this.alreadyRunningCount = alreadyRunningCount;
        this.failures = List.copyOf(failures);
        if (alreadyRunningCount < 0) {
            throw new IllegalArgumentException("Already running count cannot be negative");
        }
    }

    public List<Service> getStartedServices() {
        return startedServices;
    }

    public int getAlreadyRunningCount() {
        return alreadyRunningCount;
    }

    public int getFailedCount() {
        return failures.size();
    }

    public List<Failure> getFailures() {
        return failures;
    }

    /** The failed target and explanation, without Swing formatting. */
    public static final class Failure {
        private final Service service;
        private final String reason;

        public Failure(Service service, String reason) {
            this.service = Objects.requireNonNull(service, "service");
            this.reason = Objects.requireNonNull(reason, "reason");
        }

        public Service getService() { return service; }
        public String getReason() { return reason; }
    }
}
