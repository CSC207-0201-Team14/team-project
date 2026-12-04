package view;

import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import interface_adapter.configure_monitored_system.ConfigurationController;
import interface_adapter.configure_monitored_system.ConfigurationPresenter;
import interface_adapter.configure_monitored_system.ConfigurationViewModel;
import use_case.configure_monitored_system.ConfigurationInteractor;
import use_case.configure_monitored_system.ConfigurationLoadResult;
import use_case.configure_monitored_system.ConfigurationRepository;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static support.Checks.check;
import static support.TestData.service;

/** Drives the Configure panel with queued work and an in-memory repository. */
public final class ConfigurationEditorChecks {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            startupAndReloadRetainTheSelectedSystem();
            removesOnlyEdgesThatReferenceTheRemovedService();
            removesASelectedEdgeWithoutDeletingItsServices();
            newDraftSavesWithFreshIdentityAndCleanFields();
            editingMetadataRetainsExactPolicies();
            validationErrorKeepsTheDraftAvailableForRetry();
            skippedFilesWarnWhileValidSystemsRemainEditable();
            decliningDiscardKeepsDirtyDraftAcrossActions();
            confirmingDiscardReloadsTheSavedMap();
        });
        System.out.println("UC1 configuration editor checks passed");
    }

    private static void startupAndReloadRetainTheSelectedSystem() {
        Fixture fixture = new Fixture();
        check(fixture.worker.size() == 1 && !fixture.button("Save configuration").isEnabled()
                        && !fixture.picker.isEnabled() && !fixture.view.confirmClose(),
                "The editor blocks save, selection and close while the initial load is pending");
        fixture.finishWork();

        check(fixture.picker.getItemCount() == 3 && fixture.name.getText().equals("A Store"),
                "Initial load lists both saved systems and a new-system choice");
        check(fixture.view.confirmClose(), "A loaded, untouched draft can close");
        fixture.picker.setSelectedIndex(2);
        check(fixture.name.getText().equals("Z Sandbox") && fixture.serviceList.getModel().getSize() == 0,
                "Selecting another system opens its own fields and roster");

        var externalRename = new MonitoredSystem(fixture.sandboxId, "A Sandbox", "Updated outside the editor",
                List.of(), List.of());
        fixture.repository.save(externalRename);
        fixture.button("Reload").doClick(0);
        check(fixture.worker.size() == 1 && !fixture.button("Reload").isEnabled(),
                "Reload uses the worker and disables actions while the roster is loading");
        fixture.finishWork();
        check(fixture.picker.getSelectedIndex() == 1 && fixture.name.getText().equals("A Sandbox"),
                "Reload follows the selected ID when the new name moves it in the picker");
        check(fixture.description.getText().equals("Updated outside the editor"),
                "Reload replaces fields with the selected system's saved version");
    }

    private static void removesOnlyEdgesThatReferenceTheRemovedService() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        check(fixture.dependencyList.getModel().getSize() == 3, "The editor initially displays the saved graph");
        check(!fixture.remove("Remove selected service").isEnabled(), "Service deletion requires a selection");
        fixture.serviceList.setSelectedIndex(1);
        fixture.remove("Remove selected service").doClick(0);
        check(fixture.serviceList.getModel().getSize() == 2 && fixture.dependencyList.getModel().getSize() == 1,
                "Removing a service clears its incoming and outgoing edges, leaving independent edges");
        check(fixture.dependencyList.getModel().getElementAt(0).equals("API depends on Worker"),
                "The remaining edge is still displayed in the original direction");
        check(fixture.repository.findById(fixture.storeId).orElseThrow().getServices().size() == 3,
                "Removing a service affects only the draft until it is saved");

        fixture.button("Save configuration").doClick(0);
        check(!fixture.button("Save configuration").isEnabled() && !fixture.view.confirmClose(),
                "The save in progress cannot be submitted again or interrupted by closing");
        fixture.finishWork();
        MonitoredSystem saved = fixture.repository.findById(fixture.storeId).orElseThrow();
        check(saved.getServices().stream().map(Service::getId).collect(Collectors.toList())
                        .equals(List.of(fixture.apiId, fixture.workerId)),
                "Save retains the unaffected service IDs");
        check(saved.getDependencies().equals(List.of(fixture.independent)),
                "Save retains the independent edge and its ID");
        check(fixture.button("Save configuration").isEnabled() && fixture.view.confirmClose(),
                "A successful save reopens a clean draft and reenables the editor");
    }

    private static void removesASelectedEdgeWithoutDeletingItsServices() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        check(!fixture.remove("Remove selected dependency").isEnabled(), "Dependency deletion requires a selection");
        fixture.dependencyList.setSelectedIndex(2);
        fixture.remove("Remove selected dependency").doClick(0);
        fixture.button("Save configuration").doClick(0);
        fixture.finishWork();

        MonitoredSystem saved = fixture.repository.findById(fixture.storeId).orElseThrow();
        check(saved.getServices().size() == 3, "Removing an edge retains the complete roster");
        check(saved.getDependencies().size() == 2 && !saved.getDependencies().contains(fixture.independent),
                "Only the selected edge was removed");
        check(fixture.button("Add dependency").isEnabled(), "The remaining roster can still accept dependencies");
    }

    private static void newDraftSavesWithFreshIdentityAndCleanFields() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        fixture.button("New system").doClick(0);
        check(fixture.name.getText().isEmpty() && fixture.description.getText().isEmpty()
                        && fixture.serviceList.getModel().getSize() == 0
                        && fixture.dependencyList.getModel().getSize() == 0,
                "A new draft starts without fields or roster copied from the selected system");
        check(!fixture.button("Add dependency").isEnabled(), "An empty roster cannot define an edge");

        fixture.name.setText("Parallel Sandbox");
        fixture.description.setText("Independent draft");
        fixture.button("Save configuration").doClick(0);
        fixture.finishWork();
        MonitoredSystem created = fixture.repository.findAll().getSystems().stream()
                .filter(system -> system.getName().equals("Parallel Sandbox")).findFirst().orElseThrow();
        check(!created.getId().equals(fixture.storeId) && !created.getId().equals(fixture.sandboxId),
                "Saving a new draft creates a new system ID");
        check(fixture.picker.getItemCount() == 4 && fixture.name.getText().equals(created.getName()),
                "The saved system is selected and the earlier systems remain in the picker");
        check(created.getDescription().equals("Independent draft") && created.getServices().isEmpty(),
                "System metadata and its empty roster survive reloading");
    }

    private static void editingMetadataRetainsExactPolicies() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        fixture.description.setText("First line\nSecond line");
        fixture.button("Save configuration").doClick(0);
        fixture.finishWork();

        MonitoredSystem saved = fixture.repository.findById(fixture.storeId).orElseThrow();
        Service first = saved.getServices().get(0);
        check(first.getMonitoringPolicy().getCheckInterval().equals(Duration.ofNanos(1))
                        && first.getMonitoringPolicy().getTimeout().equals(Duration.ofNanos(1_234_567_891)),
                "Opening the draft and saving a metadata edit preserves sub-millisecond policy precision");
        check(first.getMonitoringPolicy().getFailureThreshold() == 4
                        && first.getMonitoringPolicy().getRecoveryThreshold() == 3,
                "Reopening a draft keeps its independent failure and recovery thresholds");
        check(first.getMonitoringTarget().getEndpoint().orElseThrow().getRawQuery().equals("q=a%2Fb"),
                "Opening and resaving preserves the raw endpoint encoding");
        check(saved.getDescription().equals("First line\nSecond line"), "Multiline description survives save");
    }

    private static void validationErrorKeepsTheDraftAvailableForRetry() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        fixture.name.setText("   ");
        fixture.description.setText("Keep this draft");
        fixture.button("Save configuration").doClick(0);
        fixture.finishWork();

        check(fixture.dialogs.errors.equals(List.of("System name must not be blank")),
                "Invalid input displays the use case's validation message");
        check(fixture.name.getText().equals("   ") && fixture.description.getText().equals("Keep this draft"),
                "Validation failure leaves the attempted changes in the editor");
        check(fixture.repository.findById(fixture.storeId).orElseThrow()
                        .getDescription().equals("Initial description"),
                "Validation failure leaves the saved configuration intact");

        check(fixture.button("Save configuration").isEnabled(), "Save is available after a validation error");
        fixture.name.setText("Corrected Store");
        fixture.button("Save configuration").doClick(0);
        fixture.finishWork();
        check(fixture.repository.findById(fixture.storeId).orElseThrow().getDescription().equals("Keep this draft")
                        && fixture.dialogs.errors.size() == 1 && fixture.view.confirmClose(),
                "Correcting the name saves the retained draft and clears the unsaved state");
    }

    private static void skippedFilesWarnWhileValidSystemsRemainEditable() {
        Fixture fixture = new Fixture();
        List<String> skippedFiles = List.of("bad.json", "unreadable.json");
        fixture.repository.skippedFiles = skippedFiles;
        fixture.finishWork();

        check(fixture.dialogs.skippedWarnings.equals(List.of(skippedFiles)) && fixture.dialogs.errors.isEmpty(),
                "A partial load warns with the skipped filenames");
        check(fixture.picker.getItemCount() == 3 && fixture.name.getText().equals("A Store")
                        && fixture.button("Save configuration").isEnabled(),
                "The successfully loaded systems remain available for editing");

        fixture.repository.skippedFiles = List.of();
        fixture.button("Reload").doClick(0);
        fixture.finishWork();
        check(fixture.dialogs.skippedWarnings.size() == 1, "A clean reload does not show a second warning");
    }

    private static void decliningDiscardKeepsDirtyDraftAcrossActions() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        fixture.description.setText("Unsaved description");

        fixture.picker.setSelectedIndex(2);
        fixture.button("New system").doClick(0);
        fixture.button("Reload").doClick(0);
        check(!fixture.view.confirmClose(), "Declining discard prevents closing a dirty editor");
        check(fixture.dialogs.discardPrompts == 4 && fixture.worker.isEmpty(),
                "Switch, new, reload and close each ask before discarding");
        check(fixture.picker.getSelectedIndex() == 1 && fixture.name.getText().equals("A Store")
                        && fixture.description.getText().equals("Unsaved description"),
                "Declining restores the selection and retains the unsaved fields");

        fixture.dialogs.discardConfirmed = true;
        fixture.picker.setSelectedIndex(2);
        check(fixture.name.getText().equals("Z Sandbox") && fixture.description.getText().isEmpty(),
                "Confirming a switch opens the newly selected system");
        check(fixture.view.confirmClose() && fixture.dialogs.discardPrompts == 5,
                "A clean draft can close without another prompt");
    }

    private static void confirmingDiscardReloadsTheSavedMap() {
        Fixture fixture = new Fixture();
        fixture.finishWork();
        fixture.serviceList.setSelectedIndex(1);
        fixture.remove("Remove selected service").doClick(0);
        check(fixture.serviceList.getModel().getSize() == 2 && !fixture.view.confirmClose(),
                "A service map edit alone marks the draft as unsaved");

        fixture.dialogs.discardConfirmed = true;
        check(fixture.view.confirmClose(), "Confirming discard lets the window close");
        fixture.button("Reload").doClick(0);
        fixture.finishWork();
        check(fixture.serviceList.getModel().getSize() == 3 && fixture.dependencyList.getModel().getSize() == 3,
                "Confirming reload discards the unsaved removal and restores the saved map");
        check(fixture.view.confirmClose() && fixture.dialogs.discardPrompts == 3,
                "The reloaded draft is clean");
    }

    private static final class Fixture {
        private final UUID storeId = UUID.randomUUID();
        private final UUID sandboxId = UUID.randomUUID();
        private final UUID apiId = UUID.randomUUID();
        private final UUID workerId = UUID.randomUUID();
        private final Dependency independent = new Dependency(UUID.randomUUID(), apiId, workerId);
        private final Queue<Runnable> worker = new ArrayDeque<>();
        private final MemoryRepository repository = new MemoryRepository();
        private final ConfigurationViewModel model = new ConfigurationViewModel();
        private final RecordingDialogs dialogs = new RecordingDialogs();
        private final ConfigurationView view = new ConfigurationView(model, dialogs);
        private final JTextField name = (JTextField) labelled("System name");
        private final JTextArea description = (JTextArea) labelled("Description");
        private final JComboBox<?> picker = (JComboBox<?>) labelled("Monitored system");
        private final JList<?> serviceList = (JList<?>) labelled("Services");
        private final JList<?> dependencyList = (JList<?>) labelled("Dependencies");

        Fixture() {
            var api = new Service(apiId, storeId, "API",
                    MonitoringTarget.http(URI.create("http://localhost/ready?q=a%2Fb")),
                    new MonitoringPolicy(Duration.ofNanos(1), Duration.ofNanos(1_234_567_891), 4, 3));
            var database = service(UUID.randomUUID(), storeId, "Database", MonitoringTarget.docker("db"));
            var workerService = service(workerId, storeId, "Worker", MonitoringTarget.docker("worker"));
            repository.save(new MonitoredSystem(storeId, "A Store", "Initial description",
                    List.of(api, database, workerService),
                    List.of(new Dependency(UUID.randomUUID(), apiId, database.getId()),
                            new Dependency(UUID.randomUUID(), database.getId(), workerId), independent)));
            repository.save(new MonitoredSystem(sandboxId, "Z Sandbox", "", List.of(), List.of()));
            var presenter = new ConfigurationPresenter(model, Runnable::run);
            view.connect(new ConfigurationController(new ConfigurationInteractor(repository, presenter), worker::add));
        }

        void finishWork() {
            check(worker.size() == 1, "Exactly one action is pending");
            worker.remove().run();
        }

        JButton button(String text) {
            return find(view, JButton.class, item -> text.equals(item.getText()));
        }

        JButton remove(String accessibleName) {
            return find(view, JButton.class,
                    item -> accessibleName.equals(item.getAccessibleContext().getAccessibleName()));
        }

        Component labelled(String text) {
            return find(view, JLabel.class, item -> text.equals(item.getText())).getLabelFor();
        }
    }

    private static <T extends Component> T find(Container root, Class<T> type, Predicate<T> predicate) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component) && predicate.test(type.cast(component))) {
                return type.cast(component);
            }
            if (component instanceof Container) {
                T nested = find((Container) component, type, predicate);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static final class RecordingDialogs implements ConfigurationDialogs {
        private final List<String> errors = new ArrayList<>();
        private final List<List<String>> skippedWarnings = new ArrayList<>();
        private int discardPrompts;
        private boolean discardConfirmed;

        @Override
        public void showError(Component parent, String message) {
            errors.add(message);
        }

        @Override
        public void showSkippedFiles(Component parent, List<String> filenames) {
            skippedWarnings.add(List.copyOf(filenames));
        }

        @Override
        public boolean confirmDiscard(Component parent) {
            discardPrompts++;
            return discardConfirmed;
        }

        @Override
        public boolean confirmDependency(Component parent, JPanel form) {
            throw new AssertionError("Unexpected add-dependency dialog");
        }
    }

    private static final class MemoryRepository implements ConfigurationRepository {
        private final Map<UUID, MonitoredSystem> systems = new LinkedHashMap<>();
        private List<String> skippedFiles = List.of();

        @Override
        public ConfigurationLoadResult findAll() {
            List<MonitoredSystem> sorted = new ArrayList<>(systems.values());
            sorted.sort(Comparator.comparing(MonitoredSystem::getName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(MonitoredSystem::getId));
            return new ConfigurationLoadResult(sorted, skippedFiles);
        }

        @Override
        public Optional<MonitoredSystem> findById(UUID id) {
            return Optional.ofNullable(systems.get(id));
        }

        @Override
        public void save(MonitoredSystem system) {
            systems.put(system.getId(), system);
        }
    }
}
