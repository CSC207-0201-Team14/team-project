package interface_adapter.configure_monitored_system;

import entity.MonitoredSystem;
import use_case.configure_monitored_system.ConfigurationInput;
import use_case.configure_monitored_system.ConfigurationInputBoundary;
import use_case.configure_monitored_system.ConfigurationLoadResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static support.Checks.check;

/** Verifies the separate worker and UI dispatch boundaries with deterministic executors. */
public final class ConfigurationControllerChecks {
    public static void main(String[] args) {
        queuesRequestsWithoutPublishingEarly();
        preservesQueuedSaveAndReloadOrder();
        System.out.println("UC1 configuration controller checks passed");
    }

    private static void queuesRequestsWithoutPublishingEarly() {
        Fixture fixture = new Fixture();
        ConfigurationInput draft = emptyDraft();
        fixture.controller.loadSystems();
        fixture.controller.save(draft);
        check(fixture.worker.size() == 2 && fixture.ui.isEmpty() && fixture.calls.isEmpty(),
                "The controller submits requests to the worker without invoking the input directly");
        fixture.worker.remove().run();
        check(fixture.calls.equals(List.of("load")) && fixture.events.isEmpty(),
                "Loading runs first and the result waits on the UI executor");
        check(fixture.model.getLoaded().getSystems().isEmpty(), "The view model has not received the queued roster");

        fixture.ui.remove().run();
        check(fixture.events.equals(List.of(ConfigurationViewModel.SYSTEMS))
                        && fixture.model.getLoaded().getSystems().equals(List.of(fixture.before)),
                "Running the UI callback delivers the roster once");
        fixture.worker.remove().run();
        check(fixture.submitted.equals(List.of(draft)) && fixture.model.getSaved() == null,
                "The worker receives the exact draft before any saved event");
        fixture.ui.remove().run();
        check(fixture.events.equals(List.of(ConfigurationViewModel.SYSTEMS, ConfigurationViewModel.SAVED))
                        && fixture.model.getSaved() == fixture.after,
                "The saved object becomes available during its named UI callback");
    }

    private static void preservesQueuedSaveAndReloadOrder() {
        Fixture fixture = new Fixture();
        ConfigurationInput first = emptyDraft();
        ConfigurationInput second = emptyDraft();
        fixture.controller.save(first);
        fixture.controller.loadSystems();
        fixture.controller.save(second);
        drain(fixture.worker);
        check(fixture.calls.equals(List.of("save", "load", "save"))
                        && fixture.submitted.equals(List.of(first, second)),
                "Each queued save keeps its own draft and executes in worker order");
        check(fixture.ui.size() == 3 && fixture.events.isEmpty(), "Every completed request queues one UI delivery");
        drain(fixture.ui);
        check(fixture.events.equals(List.of(ConfigurationViewModel.SAVED, ConfigurationViewModel.SYSTEMS,
                        ConfigurationViewModel.SAVED)),
                "UI observers receive the worker results in submission order");
        check(fixture.model.getLoaded().getSystems().equals(List.of(fixture.after)),
                "Reload sees the configuration written by the preceding save");
    }

    private static ConfigurationInput emptyDraft() {
        return new ConfigurationInput(UUID.randomUUID(), "Store", "", List.of(), List.of());
    }

    private static void drain(Queue<Runnable> queue) {
        while (!queue.isEmpty()) {
            queue.remove().run();
        }
    }

    private static final class Fixture implements ConfigurationInputBoundary {
        private final Queue<Runnable> worker = new ArrayDeque<>();
        private final Queue<Runnable> ui = new ArrayDeque<>();
        private final List<String> calls = new ArrayList<>();
        private final List<String> events = new ArrayList<>();
        private final List<ConfigurationInput> submitted = new ArrayList<>();
        private final MonitoredSystem before =
                new MonitoredSystem(UUID.randomUUID(), "Before", "", List.of(), List.of());
        private final MonitoredSystem after = new MonitoredSystem(before.getId(), "After", "", List.of(), List.of());
        private final ConfigurationViewModel model = new ConfigurationViewModel();
        private final ConfigurationPresenter presenter = new ConfigurationPresenter(model, ui::add);
        private final ConfigurationController controller = new ConfigurationController(this, worker::add);
        private MonitoredSystem stored = before;

        Fixture() {
            model.addPropertyChangeListener(event -> events.add(event.getPropertyName()));
        }

        @Override
        public void loadSystems() {
            calls.add("load");
            presenter.presentSystems(new ConfigurationLoadResult(List.of(stored), List.of()));
        }

        @Override
        public void save(ConfigurationInput draft) {
            calls.add("save");
            submitted.add(draft);
            stored = after;
            presenter.presentSaved(stored);
        }
    }
}
