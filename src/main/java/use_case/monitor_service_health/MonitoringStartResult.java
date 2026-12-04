package use_case.monitor_service_health;

import entity.Service;

import java.util.List;

/** Outcome of starting a saved system's services. */
public final class MonitoringStartResult {
    private final List<Service> startedServices;
    private final int alreadyRunningCount;
    private final int failedCount;

    public MonitoringStartResult(List<Service> startedServices, int alreadyRunningCount, int failedCount) {
        this.startedServices = List.copyOf(startedServices);
        this.alreadyRunningCount = alreadyRunningCount;
        this.failedCount = failedCount;
    }

    public List<Service> getStartedServices() {
        return startedServices;
    }

    public int getAlreadyRunningCount() {
        return alreadyRunningCount;
    }

    public int getFailedCount() {
        return failedCount;
    }
}
