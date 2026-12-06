package use_case.investigate_incident;

import entity.FailureEvent;
import entity.HealthCheckResult;
import use_case.shared.ConfigurationSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable evidence shared by pure diagnosis and correlation policies. */
public final class DiagnosticSnapshot {
    private final ConfigurationSnapshot configuration;
    private final List<FailureEvent> failures;
    private final List<HealthCheckResult> observations;
    private final Instant assessedAt;
    private final Instant earliestEvidence;
    private final DependencyGraph graph;

    public DiagnosticSnapshot(ConfigurationSnapshot configuration, List<FailureEvent> failures,
                              List<HealthCheckResult> observations, Instant assessedAt, Duration evidenceWindow) {
        if (evidenceWindow.isNegative() || evidenceWindow.isZero()) {
            throw new IllegalArgumentException("Evidence window must be positive");
        }
        this.configuration = configuration;
        this.failures = List.copyOf(failures);
        this.assessedAt = assessedAt;
        this.earliestEvidence = assessedAt.minus(evidenceWindow);
        List<HealthCheckResult> combined = new ArrayList<>(observations);
        failures.forEach(failure -> combined.addAll(failure.getEvidence()));
        this.observations = List.copyOf(combined);
        this.graph = new DependencyGraph(configuration.getSystem().getDependencies());
    }

    /** Conflicting outcomes at the latest timestamp are insufficient to assert failure. */
    public Optional<HealthCheckResult> currentFailure(UUID serviceId) {
        List<HealthCheckResult> available = new ArrayList<>();
        for (HealthCheckResult result : observations) {
            if (result.getServiceId().equals(serviceId) && !result.getTimestamp().isAfter(assessedAt)
                    && !result.getTimestamp().isBefore(earliestEvidence)) {
                available.add(result);
            }
        }
        available.sort(Comparator.comparing(HealthCheckResult::getTimestamp).reversed()
                .thenComparing(HealthCheckResult::getId));
        if (available.isEmpty()) {
            return Optional.empty();
        }
        HealthCheckResult latest = available.get(0);
        for (HealthCheckResult result : available) {
            if (result.getTimestamp().equals(latest.getTimestamp())
                    && result.getOutcome() != HealthCheckResult.Outcome.FAIL) {
                return Optional.empty();
            }
        }
        return Optional.of(latest);
    }

    /**
     * The first failed check of the service's current failure: the earliest failure in the evidence window after
     * its latest passing check. Monitoring errors neither start nor end the failure. Present exactly when the
     * service is currently failing ({@link #currentFailure}): the current failure itself follows the latest pass.
     */
    public Optional<HealthCheckResult> failureOnset(UUID serviceId) {
        if (currentFailure(serviceId).isEmpty()) {
            return Optional.empty();
        }
        List<HealthCheckResult> inWindow = new ArrayList<>();
        for (HealthCheckResult result : observations) {
            if (result.getServiceId().equals(serviceId) && !result.getTimestamp().isAfter(assessedAt)
                    && !result.getTimestamp().isBefore(earliestEvidence)) {
                inWindow.add(result);
            }
        }
        inWindow.sort(Comparator.comparing(HealthCheckResult::getTimestamp).thenComparing(HealthCheckResult::getId));
        Instant lastPass = null;
        for (HealthCheckResult result : inWindow) {
            if (result.getOutcome() == HealthCheckResult.Outcome.PASS) {
                lastPass = result.getTimestamp();
            }
        }
        Instant after = lastPass;
        return inWindow.stream()
                .filter(result -> result.getOutcome() == HealthCheckResult.Outcome.FAIL
                        && (after == null || result.getTimestamp().isAfter(after)))
                .findFirst();
    }

    /**
     * Only a passing check interrupts evidence of continuous failure. A monitoring error is unknown health,
     * so it neither confirms nor ends the failure; the latest result must still be a failure.
     */
    public boolean isContinuingFailure(FailureEvent failure) {
        if (failure.getTimestamp().isBefore(earliestEvidence)
                || currentFailure(failure.getServiceId()).isEmpty()) {
            return false;
        }
        return observations.stream().noneMatch(result -> result.getServiceId().equals(failure.getServiceId())
                && !result.getTimestamp().isBefore(failure.getTimestamp())
                && !result.getTimestamp().isAfter(assessedAt)
                && result.getOutcome() == HealthCheckResult.Outcome.PASS);
    }

    public ConfigurationSnapshot getConfiguration() { return configuration; }
    public List<FailureEvent> getFailures() { return failures; }
    public Instant getAssessedAt() { return assessedAt; }
    public DependencyGraph getGraph() { return graph; }
}
