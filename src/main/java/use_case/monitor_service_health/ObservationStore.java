package use_case.monitor_service_health;

import entity.HealthCheckResult;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Stores health check observations and provides service history. */
public interface ObservationStore {

    /**
     * Saves an observation.
     *
     * @throws ObservationStoreException if the observation cannot be saved
     */
    void save(HealthCheckResult result);

    /**
     * Returns observations from oldest to newest, or an empty list.
     *
     * @throws ObservationStoreException if history cannot be read
     */
    List<HealthCheckResult> findByServiceId(UUID serviceId);

    /**
     * Returns observations inside the inclusive time range, oldest first.
     * Persistent stores should override this method to avoid reading full history.
     *
     * @throws ObservationStoreException if history cannot be read
     */
    default List<HealthCheckResult> findByServiceIdBetween(
            UUID serviceId, Instant earliest, Instant latest) {
        Objects.requireNonNull(serviceId, "serviceId");
        Objects.requireNonNull(earliest, "earliest");
        Objects.requireNonNull(latest, "latest");
        if (earliest.isAfter(latest)) {
            throw new IllegalArgumentException("Earliest must not be after latest");
        }

        return findByServiceId(serviceId).stream()
                .filter(result -> !result.getTimestamp().isBefore(earliest)
                        && !result.getTimestamp().isAfter(latest))
                .collect(Collectors.toUnmodifiableList());
    }
}