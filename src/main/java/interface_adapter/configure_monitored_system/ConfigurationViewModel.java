package interface_adapter.configure_monitored_system;

import entity.MonitoredSystem;
import use_case.configure_monitored_system.ConfigurationLoadResult;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.List;
import java.util.Objects;

/** Published state for the Configure screen. The editable form remains a local draft. */
public final class ConfigurationViewModel {
    public static final String SYSTEMS = "systems";
    public static final String SAVED = "saved";
    public static final String ERROR = "error";

    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private ConfigurationLoadResult loaded = new ConfigurationLoadResult(List.of(), List.of());
    private MonitoredSystem saved;
    private String error = "";

    public ConfigurationLoadResult getLoaded() {
        return loaded;
    }

    public MonitoredSystem getSaved() {
        return saved;
    }

    public String getError() {
        return error;
    }

    void showSystems(ConfigurationLoadResult result) {
        loaded = Objects.requireNonNull(result, "result");
        changes.firePropertyChange(SYSTEMS, null, loaded);
    }

    void showSaved(MonitoredSystem system) {
        saved = Objects.requireNonNull(system, "system");
        changes.firePropertyChange(SAVED, null, saved);
    }

    void showError(String message) {
        error = Objects.requireNonNull(message, "message");
        changes.firePropertyChange(ERROR, null, error);
    }

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }
}
