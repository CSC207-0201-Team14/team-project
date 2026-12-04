package interface_adapter.configure_monitored_system;

import entity.MonitoredSystem;
import use_case.configure_monitored_system.ConfigurationLoadResult;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.stream.Collectors;

import static support.Checks.check;

public final class ConfigurationPresenterChecks {
    public static void main(String[] args) {
        ConfigurationViewModel model = new ConfigurationViewModel();
        Queue<Runnable> pending = new ArrayDeque<>();
        ConfigurationPresenter presenter = new ConfigurationPresenter(model, pending::add);
        List<PropertyChangeEvent> events = new ArrayList<>();
        PropertyChangeListener listener = events::add;
        model.addPropertyChangeListener(listener);

        MonitoredSystem system = new MonitoredSystem(UUID.randomUUID(), "Orders", "", List.of(), List.of());
        ConfigurationLoadResult result = new ConfigurationLoadResult(List.of(system), List.of("unreadable.json"));
        presenter.presentSystems(result);
        presenter.presentSaved(system);
        presenter.presentError("Could not save configuration.");
        check(events.isEmpty() && model.getLoaded().getSystems().isEmpty(),
                "No view state is published before the provided executor runs");

        pending.remove().run();
        check(model.getLoaded().getSystems().equals(List.of(system))
                        && model.getLoaded().getSkippedFiles().equals(List.of("unreadable.json")),
                "Load publishes the saved roster and skipped filenames together");
        pending.remove().run();
        pending.remove().run();
        check(model.getSaved() == system && model.getError().equals("Could not save configuration."),
                "Save and error notifications leave their payloads available to observers");
        check(events.stream().map(PropertyChangeEvent::getPropertyName).collect(Collectors.toList())
                        .equals(List.of(ConfigurationViewModel.SYSTEMS, ConfigurationViewModel.SAVED,
                                ConfigurationViewModel.ERROR)),
                "The presenter publishes named events in submission order");

        presenter.presentError("Could not save configuration.");
        pending.remove().run();
        check(events.size() == 4, "A retry with the same error still notifies observers");
        model.removePropertyChangeListener(listener);
        presenter.presentSaved(system);
        pending.remove().run();
        check(events.size() == 4, "Removed observers no longer receive updates");
        System.out.println("UC1 configuration presenter checks passed");
    }
}
