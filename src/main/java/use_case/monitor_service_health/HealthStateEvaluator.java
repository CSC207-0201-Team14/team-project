package use_case.monitor_service_health;

import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.HealthStatus;
import entity.Service;
import entity.ServiceHealth;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class HealthStateEvaluator {
    static final Comparator<HealthCheckResult> CHRONOLOGICAL =
            Comparator.comparing(HealthCheckResult::getTimestamp).thenComparing(HealthCheckResult::getId);

    public HealthEvaluation evaluate(Service service, List<HealthCheckResult> history) {
        return new Accumulator().append(service, history);
    }

    /** Threshold state, bounded by the failure threshold rather than the length of the history. */
    static final class Accumulator {
        private HealthStatus status = HealthStatus.UNKNOWN;
        private int consecutivePasses;
        private final List<HealthCheckResult> consecutiveFailures = new ArrayList<>();
        private FailureEvent latestFailure;
        private HealthCheckResult latest;

        Accumulator() { }

        Accumulator(Accumulator previous) {
            status = previous.status;
            consecutivePasses = previous.consecutivePasses;
            consecutiveFailures.addAll(previous.consecutiveFailures);
            latestFailure = previous.latestFailure;
            latest = previous.latest;
        }

        HealthCheckResult latest() {
            return latest;
        }

        HealthEvaluation append(Service service, List<HealthCheckResult> history) {
            Objects.requireNonNull(service, "service");
            Objects.requireNonNull(history, "history");
            List<HealthCheckResult> observations = new ArrayList<>(history);
            Set<UUID> ids = new HashSet<>();
            for (HealthCheckResult result : observations) {
                Objects.requireNonNull(result, "observation");
                if (!result.getServiceId().equals(service.getId()) || !ids.add(result.getId())) {
                    throw new IllegalArgumentException(
                            "History must contain distinct observations for the requested service");
                }
            }
            observations.sort(CHRONOLOGICAL);
            if (latest != null && !observations.isEmpty()
                    && CHRONOLOGICAL.compare(observations.get(0), latest) <= 0) {
                throw new IllegalArgumentException("New observations must follow the evaluated history");
            }
            List<FailureEvent> events = new ArrayList<>();
            int failureThreshold = service.getMonitoringPolicy().getFailureThreshold();
            int recoveryThreshold = service.getMonitoringPolicy().getRecoveryThreshold();
            for (HealthCheckResult result : observations) {
                switch (result.getOutcome()) {
                    case PASS:
                        consecutiveFailures.clear();
                        if (consecutivePasses < recoveryThreshold) {
                            consecutivePasses++;
                        }
                        if (consecutivePasses >= recoveryThreshold) {
                            status = HealthStatus.HEALTHY;
                            latestFailure = null;
                        }
                        break;
                    case FAIL:
                        consecutivePasses = 0;
                        if (consecutiveFailures.size() < failureThreshold) {
                            consecutiveFailures.add(result);
                        }
                        if (consecutiveFailures.size() >= failureThreshold && status != HealthStatus.UNHEALTHY) {
                            status = HealthStatus.UNHEALTHY;
                            UUID eventId = UUID.nameUUIDFromBytes(
                                    ("monitoring-failure:" + result.getId()).getBytes(StandardCharsets.UTF_8));
                            latestFailure = new FailureEvent(eventId, service.getId(), result.getTimestamp(),
                                    consecutiveFailures);
                            events.add(latestFailure);
                        }
                        break;
                    case MONITORING_ERROR:
                        consecutivePasses = 0;
                        consecutiveFailures.clear();
                        status = HealthStatus.UNKNOWN;
                        latestFailure = null;
                        break;
                    default:
                        throw new IllegalStateException(
                                "Unsupported health check outcome: " + result.getOutcome());
                }
                latest = result;
            }
            ServiceHealth health = latest == null ? ServiceHealth.unobserved(service.getId())
                    : ServiceHealth.evaluated(status, latest);
            return new HealthEvaluation(health, latestFailure, events);
        }
    }
}
