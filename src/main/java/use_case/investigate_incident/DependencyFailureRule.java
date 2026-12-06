package use_case.investigate_incident;

import entity.Dependency;
import entity.DiagnosticFinding;
import entity.HealthCheckResult;
import entity.Service;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * A failed required service may explain a failure of a service that depends on it along a directed path.
 * <p>
 * The rule compares when each current failure started, not the latest checks. Services are polled on their own
 * schedules, so the most recent failed check of the required service is often later than the dependent's even
 * when it failed first. A required service whose failure was only detected later by less than one of its check
 * intervals may still have failed first, so it remains a suspected cause; a full interval later does not.
 */
public final class DependencyFailureRule implements DiagnosticRule {
    private final Supplier<UUID> ids;

    public DependencyFailureRule(Supplier<UUID> ids) {
        this.ids = ids;
    }

    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticSnapshot snapshot) {
        TreeSet<UUID> failingServices = new TreeSet<>();
        snapshot.getFailures().forEach(failure -> failingServices.add(failure.getServiceId()));
        Map<UUID, Service> configured = snapshot.getConfiguration().getSystem().getServices().stream()
                .collect(Collectors.toMap(Service::getId, Function.identity()));
        TreeSet<UUID> configuredServices = new TreeSet<>(configured.keySet());
        List<DiagnosticFinding> findings = new ArrayList<>();
        for (UUID affected : failingServices) {
            // A failure onset exists exactly when the service is currently failing, so it is the only check needed.
            Optional<HealthCheckResult> affectedOnset = snapshot.failureOnset(affected);
            if (affectedOnset.isEmpty()) {
                continue;
            }
            HealthCheckResult affectedFailure = snapshot.currentFailure(affected).orElseThrow();
            for (UUID cause : configuredServices) {
                Optional<List<Dependency>> path = snapshot.getGraph().path(affected, cause);
                Optional<HealthCheckResult> causeOnset = snapshot.failureOnset(cause);
                if (path.isEmpty() || causeOnset.isEmpty()) {
                    continue;
                }
                HealthCheckResult causeFailure = snapshot.currentFailure(cause).orElseThrow();
                Duration detectionJitter = configured.get(cause).getMonitoringPolicy().getCheckInterval();
                if (!causeOnset.get().getTimestamp()
                        .isBefore(affectedOnset.get().getTimestamp().plus(detectionJitter))) {
                    continue;
                }
                Set<UUID> evidence = new LinkedHashSet<>(List.of(affectedOnset.get().getId(),
                        affectedFailure.getId(), causeOnset.get().getId(), causeFailure.getId()));
                findings.add(new DiagnosticFinding(ids.get(), "failed-dependency", affected,
                        snapshot.getAssessedAt(), Optional.of(cause), List.copyOf(evidence), path.get(),
                        "A required service started failing before the dependent service, or within one of its "
                                + "check intervals after it, and is still failing. The dependency path supports a "
                                + "suspected cause; causation remains uncertain.",
                        List.of("Inspect the required service and the recorded dependency path.")));
            }
        }
        return List.copyOf(findings);
    }
}
