package interface_adapter.configure_monitored_system;

import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import use_case.configure_monitored_system.ServiceInput;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Editable service map for one configuration. The repository is updated only on save. */
public final class ConfigurationDraft {
    private final List<ServiceInput> services = new ArrayList<>();
    private final List<Dependency> dependencies = new ArrayList<>();
    private boolean changed;

    /** Opens an editable copy, or an empty service map for a new system. */
    public ConfigurationDraft(MonitoredSystem system) {
        if (system != null) {
            system.getServices().stream().map(ConfigurationDraft::toInput).forEach(services::add);
            dependencies.addAll(system.getDependencies());
        }
    }

    public List<ServiceInput> getServices() {
        return Collections.unmodifiableList(services);
    }

    public List<Dependency> getDependencies() {
        return Collections.unmodifiableList(dependencies);
    }

    public boolean isChanged() {
        return changed;
    }

    public void addService(ServiceInput service) {
        services.add(service);
        changed = true;
    }

    public void replaceService(int index, ServiceInput service) {
        services.set(index, service);
        changed = true;
    }

    public void removeService(int index) {
        UUID removed = services.remove(index).getId();
        dependencies.removeIf(edge -> edge.getDependentServiceId().equals(removed)
                || edge.getRequiredServiceId().equals(removed));
        changed = true;
    }

    public void addDependency(Dependency dependency) {
        dependencies.add(dependency);
        changed = true;
    }

    public void removeDependency(int index) {
        dependencies.remove(index);
        changed = true;
    }

    private static ServiceInput toInput(Service service) {
        MonitoringTarget target = service.getMonitoringTarget();
        MonitoringPolicy policy = service.getMonitoringPolicy();
        return new ServiceInput(service.getId(), service.getName(), target.getMethod(),
                target.getEndpoint().map(URI::toString).orElseGet(() -> target.getContainerId().orElseThrow()),
                milliseconds(policy.getCheckInterval()), milliseconds(policy.getTimeout()),
                Integer.toString(policy.getFailureThreshold()), Integer.toString(policy.getRecoveryThreshold()));
    }

    private static String milliseconds(Duration duration) {
        return BigDecimal.valueOf(duration.getSeconds()).movePointRight(3)
                .add(BigDecimal.valueOf(duration.getNano(), 6)).stripTrailingZeros().toPlainString();
    }
}
