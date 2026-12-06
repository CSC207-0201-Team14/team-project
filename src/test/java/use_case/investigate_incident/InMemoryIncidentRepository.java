package use_case.investigate_incident;

import entity.Incident;
import use_case.shared.IncidentRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** In-memory test double for UC3 checks. Use from the serialized UC3 caller thread. */
public final class InMemoryIncidentRepository implements IncidentRepository {
    private final Map<UUID, Incident> incidents = new LinkedHashMap<>();

    @Override
    public Optional<Incident> findById(UUID incidentId) {
        return Optional.ofNullable(incidents.get(incidentId));
    }

    @Override
    public List<Incident> findBySystemId(UUID systemId) {
        return incidents.values().stream()
                .filter(incident -> incident.getSystemId().equals(systemId))
                .collect(Collectors.toUnmodifiableList());
    }

    @Override
    public void save(Incident incident) {
        incidents.put(incident.getId(), incident);
    }
}
