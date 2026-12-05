package interface_adapter.monitor_service_health;

import entity.HealthCheckResult;
import entity.HealthStatus;
import entity.ServiceHealth;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Monitoring display state, accessed only on the Swing EDT. Results are kept per service. */
public final class MonitoringViewModel {
    public static final String SELECTION = "selection";
    public static final String RESULT = "result";
    public static final String HEALTH = "health";
    public static final String FILTER = "filter";
    public static final String ERROR = "error";
    public static final String START_RESULT = "startResult";

    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private final Map<UUID, List<HealthCheckResult>> results = new HashMap<>();
    private final Map<UUID, ServiceHealth> healthByService = new HashMap<>();
    private UUID selectedServiceId;
    private HistoryFilter historyFilter = HistoryFilter.ALL;
    private String errorMessage = "";
    private String startSummary = "";
    private List<String> startFailures = List.of();

    public String getStartSummary() { return startSummary; }
    public List<String> getStartFailures() { return startFailures; }

    public void showStartResult(String summary, List<String> failures) {
        startSummary = Objects.requireNonNull(summary, "summary");
        startFailures = List.copyOf(failures);
        changes.firePropertyChange(START_RESULT, null, startSummary);
    }

    public void selectService(UUID serviceId) {
        selectedServiceId = serviceId;
        changes.firePropertyChange(SELECTION, null, serviceId);
    }

    public List<HealthCheckResult> getResults() {
        return List.copyOf(results.getOrDefault(selectedServiceId, List.of()));
    }

    public HistoryFilter getHistoryFilter() {
        return historyFilter;
    }

    public void setHistoryFilter(HistoryFilter filter) {
        HistoryFilter previous = historyFilter;
        historyFilter = Objects.requireNonNull(filter, "filter");
        changes.firePropertyChange(FILTER, previous, historyFilter);
    }

    public List<HealthCheckResult> getFilteredResults() {
        if (historyFilter == HistoryFilter.ALL) {
            return getResults();
        }
        return results.getOrDefault(selectedServiceId, List.of()).stream()
                .filter(result -> result.getOutcome() == historyFilter.outcome)
                .collect(Collectors.toUnmodifiableList());
    }

    public int getResultCount() {
        return results.getOrDefault(selectedServiceId, List.of()).size();
    }

    public HealthStatus getHealthStatus() {
        ServiceHealth health = healthByService.get(selectedServiceId);
        return health == null ? HealthStatus.UNKNOWN : health.getStatus();
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void showResult(HealthCheckResult result) {
        Objects.requireNonNull(result, "result");
        results.computeIfAbsent(result.getServiceId(), id -> new ArrayList<>()).add(result);
        changes.firePropertyChange(RESULT, null, result);
    }

    public void showHealth(ServiceHealth health) {
        Objects.requireNonNull(health, "health");
        healthByService.put(health.getServiceId(), health);
        changes.firePropertyChange(HEALTH, null, health);
    }

    /** Errors are application-wide because MonitoringOutputBoundary does not supply a service ID. */
    public void showError(String message) {
        errorMessage = Objects.requireNonNull(message, "message");
        changes.firePropertyChange(ERROR, null, message);
    }

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }

    public enum HistoryFilter {
        ALL("All outcomes", null),
        PASSED("Passed", HealthCheckResult.Outcome.PASS),
        FAILED("Failed", HealthCheckResult.Outcome.FAIL),
        ERRORS("Monitoring errors", HealthCheckResult.Outcome.MONITORING_ERROR);

        private final String label;
        private final HealthCheckResult.Outcome outcome;

        HistoryFilter(String label, HealthCheckResult.Outcome outcome) {
            this.label = label;
            this.outcome = outcome;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
