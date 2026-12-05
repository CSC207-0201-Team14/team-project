package interface_adapter.monitor_service_health;

import entity.HealthCheckResult;
import entity.HealthStatus;
import entity.MonitoredSystem;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import entity.ServiceHealth;
import use_case.monitor_service_health.MonitoringSessionInputBoundary;
import use_case.monitor_service_health.MonitoringSessionInteractor;
import use_case.monitor_service_health.MonitoringStartResult;
import view.monitor_service_health.MonitoringView;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.beans.PropertyChangeListener;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Predicate;

/** Headless checks for service-specific display, configuration updates and EDT delivery. */
public final class MonitoringUiChecks {
    private static final UUID SYSTEM_ID = UUID.randomUUID();

    public static void main(String[] args) throws Exception {
        presenterUsesInjectedExecutor();
        SwingUtilities.invokeAndWait(() -> {
            keepsResultsWithTheirService();
            stopsObsoleteSessions();
            updatesTheSavedRoster();
            rendersHistoryAndControlsForTheSelectedService();
            filtersOutcomesWithoutChangingServiceHistory();
            startsOnlyTheSelectedSystemAndReconcilesItsEdits();
        });
        presenterDeliversOnEdt();
        System.out.println("MonitoringUiChecks passed");
    }

    private static void keepsResultsWithTheirService() {
        MonitoringViewModel model = new MonitoringViewModel();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        HealthCheckResult pass = observation(first, HealthCheckResult.Outcome.PASS);
        HealthCheckResult fail = observation(second, HealthCheckResult.Outcome.FAIL);
        model.selectService(first);
        model.showResult(pass);
        model.showHealth(ServiceHealth.evaluated(HealthStatus.HEALTHY, pass));
        model.showResult(fail);
        model.showHealth(ServiceHealth.evaluated(HealthStatus.UNHEALTHY, fail));
        require(model.getResults().equals(List.of(pass)) && model.getHealthStatus() == HealthStatus.HEALTHY,
                "A background result for another service must not replace the selected display");
        model.selectService(second);
        require(model.getResults().equals(List.of(fail)) && model.getHealthStatus() == HealthStatus.UNHEALTHY,
                "Switching services selects that service's own history and health");
        model.selectService(null);
        require(model.getResults().isEmpty() && model.getHealthStatus() == HealthStatus.UNKNOWN,
                "No selection has no results or known health");
    }

    private static void stopsObsoleteSessions() {
        Sessions sessions = new Sessions();
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringController controller = controller(sessions, model);
        UUID id = UUID.randomUUID();
        Service original = service(id, "/original", 2);
        controller.startMonitoring(original);
        require(controller.reconcileServices(List.of(service(id, "/original", 2))) == 0
                        && sessions.isMonitoring(id),
                "Reloading equivalent configuration must preserve its active session");
        require(controller.reconcileServices(List.of(service(id, "/edited", 2))) == 1
                        && !sessions.isMonitoring(id),
                "Changing the endpoint stops the old schedule instead of polling an obsolete target");
        controller.startMonitoring(original);
        require(controller.reconcileServices(List.of(service(id, "/original", 3))) == 1,
                "Changing a threshold also invalidates the old session");
        controller.startMonitoring(original);
        require(controller.reconcileServices(List.of()) == 1 && !sessions.isMonitoring(id),
                "Removing a service stops its schedule");
    }

    private static void updatesTheSavedRoster() {
        Sessions sessions = new Sessions();
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringController controller = controller(sessions, model);
        MonitoringView view = new MonitoringView(controller, model);
        Service first = service(UUID.randomUUID(), "/first", 2);
        Service second = service(UUID.randomUUID(), "/second", 2);
        view.showSystems(List.of(system(List.of(first, second))));
        JComboBox<?> services = component(view, JComboBox.class, picker -> "monitorService".equals(picker.getName()));
        require(services.getItemCount() == 2, "Both saved services must be selectable");
        services.setSelectedIndex(1);
        HealthCheckResult pass = observation(second.getId(), HealthCheckResult.Outcome.PASS);
        model.showResult(pass);
        controller.startMonitoring(second);
        Service edited = service(second.getId(), "/updated", 2);
        view.showSavedSystem(system(List.of(first, edited)));
        require(((Service) services.getSelectedItem()).getId().equals(second.getId())
                        && model.getResults().equals(List.of(pass)) && !sessions.isMonitoring(second.getId()),
                "Saving an edit preserves selection and history but cancels the obsolete session");
        view.showSavedSystem(system(List.of()));
        require(services.getItemCount() == 0 && model.getResults().isEmpty(),
                "Removing every service must clear the selected display");
    }

    private static void rendersHistoryAndControlsForTheSelectedService() {
        Sessions sessions = new Sessions();
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringController controller = controller(sessions, model);
        MonitoringView view = new MonitoringView(controller, model);
        JButton checkOnce = component(view, JButton.class, button -> button.getText().equals("Check once"));
        JButton start = component(view, JButton.class, button -> button.getText().equals("Start"));
        JButton stop = component(view, JButton.class, button -> button.getText().equals("Stop"));
        JTable history = component(view, JTable.class, table -> true);
        require(!checkOnce.isEnabled() && !start.isEnabled() && history.getRowCount() == 0,
                "A blank configuration gives an empty history and no monitoring actions");

        Service service = service(UUID.randomUUID(), "/health", 2);
        view.showSystems(List.of(system(List.of(service))));
        require(checkOnce.isEnabled() && start.isEnabled() && !stop.isEnabled(),
                "The start and one-off actions are available for a selected, stopped service");
        start.doClick(0);
        require(sessions.isMonitoring(service.getId()) && !checkOnce.isEnabled() && stop.isEnabled(),
                "An active session enables Stop and disables one-off checks");
        stop.doClick(0);
        require(!sessions.isMonitoring(service.getId()) && checkOnce.isEnabled() && !stop.isEnabled(),
                "Stopping restores the one-off and start actions");

        HealthCheckResult failed = observation(service.getId(), HealthCheckResult.Outcome.FAIL);
        model.showResult(failed);
        model.showHealth(ServiceHealth.evaluated(HealthStatus.UNHEALTHY, failed));
        require(history.getRowCount() == 1 && history.getValueAt(0, 1) == HealthCheckResult.Outcome.FAIL,
                "The result is shown as text in the history");
        JComponent result = (JComponent) history.prepareRenderer(history.getCellRenderer(0, 1), 0, 1);
        require("FAIL".equals(result.getToolTipText()), "The result tooltip preserves the full outcome");
        require(component(view, JLabel.class, label -> label.getText().equals("Health: UNHEALTHY")) != null,
                "The current health remains readable without color");
        require(component(view, JLabel.class, label -> label.getText().equals("1 check recorded")) != null,
                "The history footer reflects the number of displayed rows");
    }

    private static void filtersOutcomesWithoutChangingServiceHistory() {
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringView view = new MonitoringView(controller(new Sessions(), model), model);
        JComboBox<?> filter = component(view, JComboBox.class, picker -> "monitorHistoryFilter".equals(picker.getName()));
        JComboBox<?> services = component(view, JComboBox.class, picker -> "monitorService".equals(picker.getName()));
        JTable history = component(view, JTable.class, table -> true);
        require(!filter.isEnabled(), "An empty configuration has no history to filter");

        UUID apiId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        view.showSystems(List.of(system(List.of(service(apiId, "/api", 2), service(workerId, "/worker", 2)))));
        require(filter.isEnabled(), "Selecting a service makes the filter available");
        model.showResult(observation(apiId, HealthCheckResult.Outcome.PASS));
        model.showResult(observation(apiId, HealthCheckResult.Outcome.FAIL));
        model.showResult(observation(apiId, HealthCheckResult.Outcome.MONITORING_ERROR));
        require(history.getRowCount() == 3, "All outcomes are visible by default");

        chooseFilter(filter, "Failed");
        require(history.getRowCount() == 1 && history.getValueAt(0, 1) == HealthCheckResult.Outcome.FAIL
                        && model.getResults().size() == 3,
                "A filter changes displayed rows while preserving recorded checks");
        require(component(view, JLabel.class, label -> label.getText().equals("Showing 1 of 3 checks")) != null,
                "The history count distinguishes matching rows from recorded checks");
        model.showResult(observation(apiId, HealthCheckResult.Outcome.FAIL));
        require(history.getRowCount() == 2, "A new matching result appears with the active filter");
        model.showResult(observation(apiId, HealthCheckResult.Outcome.PASS));
        require(history.getRowCount() == 2, "New nonmatching results remain out of the filtered table");

        model.showResult(observation(workerId, HealthCheckResult.Outcome.PASS));
        services.setSelectedIndex(1);
        require(history.getRowCount() == 0 && model.getResults().size() == 1,
                "Changing service preserves the filter and uses only the new selection's history");
        require(component(view, JLabel.class, label -> label.getText().equals("No matching checks among 1 recorded.")) != null,
                "A filter with no matches explains that recorded checks still exist");

        chooseFilter(filter, "All outcomes");
        require(history.getRowCount() == 1 && history.getValueAt(0, 1) == HealthCheckResult.Outcome.PASS,
                "Clearing the filter restores the recorded check");
        services.setSelectedIndex(0);
        chooseFilter(filter, "Monitoring errors");
        require(history.getRowCount() == 1
                        && history.getValueAt(0, 1) == HealthCheckResult.Outcome.MONITORING_ERROR,
                "Monitoring errors can be inspected separately from failed responses");
    }

    private static void chooseFilter(JComboBox<?> filter, String label) {
        for (int index = 0; index < filter.getItemCount(); index++) {
            if (filter.getItemAt(index).toString().equals(label)) {
                filter.setSelectedIndex(index);
                return;
            }
        }
        throw new AssertionError("Missing history filter " + label);
    }

    private static void startsOnlyTheSelectedSystemAndReconcilesItsEdits() {
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringPresenter presenter = new MonitoringPresenter(model, Runnable::run);
        List<Duration> scheduled = new ArrayList<>();
        List<Duration> cancelled = new ArrayList<>();
        MonitoringSessionInputBoundary sessions = new MonitoringSessionInteractor(service -> { }, (check, interval) -> {
            scheduled.add(interval);
            if (interval.equals(Duration.ofSeconds(3))) {
                throw new IllegalStateException("Test rejection");
            }
            return () -> cancelled.add(interval);
        }, presenter);
        MonitoringController controller = new MonitoringController(service -> { }, sessions);
        MonitoringView view = new MonitoringView(controller, model);
        JButton startAll = component(view, JButton.class, button -> button.getText().equals("Start all"));
        JButton stopAll = component(view, JButton.class, button -> button.getText().equals("Stop all"));
        JComboBox<?> systems = component(view, JComboBox.class, picker -> "monitorSystem".equals(picker.getName()));
        require(!startAll.isEnabled(), "No selected system means there is nothing to start");
        require(stopAll.getToolTipText().contains("every system"), "Stop all states its broader scope");

        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID emptyId = UUID.randomUUID();
        Service running = batchService(firstId, "Already running", 2);
        Service rejected = batchService(firstId, "Rejected", 3);
        Service next = batchService(firstId, "Next", 4);
        Service elsewhere = batchService(secondId, "Outside system", 5);
        MonitoredSystem first = new MonitoredSystem(firstId, "First", "", List.of(running, rejected, next), List.of());
        MonitoredSystem second = new MonitoredSystem(secondId, "Second", "", List.of(elsewhere), List.of());
        view.showSystems(List.of(first, second, new MonitoredSystem(emptyId, "Empty", "", List.of(), List.of())));
        systems.setSelectedIndex(2);
        require(!startAll.isEnabled(), "A selected system with no services cannot be started");
        systems.setSelectedIndex(0);

        controller.startMonitoring(running);
        require(startAll.isEnabled(), "Start all remains available when the selected service is already running");
        startAll.doClick(0);
        require(sessions.isMonitoring(running.getId()) && sessions.isMonitoring(next.getId())
                        && !sessions.isMonitoring(rejected.getId()) && !sessions.isMonitoring(elsewhere.getId()),
                "The action starts the remaining services in the selected system after a failure");
        require(scheduled.equals(List.of(Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(4))),
                "Already running services and services in other systems receive no additional schedule");
        require(component(view, JLabel.class, label ->
                label.getText().equals("1 started, 1 already running, 1 failed to start.")) != null,
                "The outcome reports successful, skipped and failed counts");
        require(startAll.isEnabled(), "A failed start can be retried");
        JTextArea failures = component(view, JTextArea.class,
                area -> "Rejected: Test rejection".equals(area.getText()));
        require(failures != null && failures.isVisible() && !failures.isEditable(),
                "The presenter-provided service name and failure reason must be visible");

        systems.setSelectedIndex(1);
        startAll.doClick(0);
        require(sessions.isMonitoring(elsewhere.getId()) && !startAll.isEnabled(),
                "Start all uses the current picker and disables when its whole system is running");
        require(failures.getText().isEmpty() && !failures.isVisible(),
                "A successful later batch clears the previous failure details");

        Service edited = new Service(next.getId(), firstId, next.getName(), next.getMonitoringTarget(),
                new MonitoringPolicy(Duration.ofSeconds(6), Duration.ofSeconds(1), 2, 2));
        view.showSavedSystem(new MonitoredSystem(firstId, "First", "", List.of(running, rejected, edited), List.of()));
        require(!sessions.isMonitoring(edited.getId()) && sessions.isMonitoring(running.getId())
                        && sessions.isMonitoring(elsewhere.getId()) && cancelled.equals(List.of(Duration.ofSeconds(4))),
                "Changing a batch-started service stops only its obsolete schedule");
        require(((MonitoredSystem) systems.getSelectedItem()).getId().equals(secondId) && !startAll.isEnabled(),
                "Saving another system keeps the current picker and its correct button state");
        stopAll.doClick(0);
        require(!sessions.isMonitoring(running.getId()) && !sessions.isMonitoring(elsewhere.getId()),
                "Stop all still stops active services across systems");
    }

    private static Service batchService(UUID system, String name, long interval) {
        return new Service(UUID.randomUUID(), system, name, MonitoringTarget.docker(name),
                new MonitoringPolicy(Duration.ofSeconds(interval), Duration.ofSeconds(1), 2, 2));
    }

    private static void presenterUsesInjectedExecutor() {
        MonitoringViewModel model = new MonitoringViewModel();
        Queue<Runnable> pending = new ArrayDeque<>();
        MonitoringPresenter presenter = new MonitoringPresenter(model, pending::add);
        List<String> events = new ArrayList<>();
        PropertyChangeListener listener = event -> events.add(event.getPropertyName());
        model.addPropertyChangeListener(listener);

        UUID id = UUID.randomUUID();
        model.selectService(id);
        var result = observation(id, HealthCheckResult.Outcome.PASS);
        presenter.presentCheckResult(result);
        presenter.presentHealth(ServiceHealth.evaluated(HealthStatus.HEALTHY, result));
        presenter.presentError("Test error");
        require(events.equals(List.of(MonitoringViewModel.SELECTION)) && model.getResults().isEmpty(),
                "Presentation waits for the injected executor");
        while (!pending.isEmpty()) {
            pending.remove().run();
        }
        require(events.equals(List.of(MonitoringViewModel.SELECTION, MonitoringViewModel.RESULT,
                        MonitoringViewModel.HEALTH, MonitoringViewModel.ERROR)),
                "Observers receive named events when the executor runs");
        require(model.getResults().equals(List.of(result)) && model.getHealthStatus() == HealthStatus.HEALTHY,
                "The injected executor can publish the result and health without Swing");
        model.removePropertyChangeListener(listener);
        model.setHistoryFilter(MonitoringViewModel.HistoryFilter.FAILED);
        require(events.size() == 4 && model.getFilteredResults().isEmpty() && model.getResultCount() == 1,
                "Filtering lives in the model and removing a listener stops notifications");
    }

    private static void presenterDeliversOnEdt() throws Exception {
        MonitoringViewModel model = new MonitoringViewModel();
        SwingUtilities.invokeAndWait(() -> model.addPropertyChangeListener(event ->
                require(SwingUtilities.isEventDispatchThread(), "Display updates must run on the EDT")));
        HealthCheckResult pass = observation(UUID.randomUUID(), HealthCheckResult.Outcome.PASS);
        MonitoringPresenter presenter = new MonitoringPresenter(model);
        // The main thread stands in for a scheduler/network worker.
        presenter.presentCheckResult(pass);
        presenter.presentHealth(ServiceHealth.evaluated(HealthStatus.HEALTHY, pass));
        presenter.presentError("A storage error");
        SwingUtilities.invokeAndWait(() -> {
            model.selectService(pass.getServiceId());
            require(model.getResults().equals(List.of(pass)) && model.getHealthStatus() == HealthStatus.HEALTHY
                            && model.getErrorMessage().equals("A storage error"),
                    "The queued presenter updates must arrive before the EDT barrier");
        });
    }

    private static MonitoringController controller(Sessions sessions, MonitoringViewModel model) {
        return new MonitoringController(service -> { }, sessions);
    }

    private static Service service(UUID id, String path, int recoveryThreshold) {
        return new Service(id, SYSTEM_ID, "Test service", MonitoringTarget.http(URI.create("http://localhost" + path)),
                new MonitoringPolicy(Duration.ofSeconds(3), Duration.ofSeconds(1), 2, recoveryThreshold));
    }

    private static MonitoredSystem system(List<Service> services) {
        // The domain requires distinct names as well as IDs.
        List<Service> named = new java.util.ArrayList<>();
        for (int i = 0; i < services.size(); i++) {
            Service service = services.get(i);
            named.add(new Service(service.getId(), SYSTEM_ID, "Service " + i,
                    service.getMonitoringTarget(), service.getMonitoringPolicy()));
        }
        return new MonitoredSystem(SYSTEM_ID, "UI check", "", named, List.of());
    }

    private static HealthCheckResult observation(UUID serviceId, HealthCheckResult.Outcome outcome) {
        return new HealthCheckResult(UUID.randomUUID(), serviceId, Instant.parse("2026-11-24T12:00:00Z"),
                outcome, OptionalLong.empty(), outcome.name());
    }

    private static <T extends Component> T component(Container parent, Class<T> type, Predicate<T> matches) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && matches.test(type.cast(child))) {
                return type.cast(child);
            }
            if (child instanceof Container) {
                T nested = component((Container) child, type, matches);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class Sessions implements MonitoringSessionInputBoundary {
        private final Map<UUID, Service> active = new HashMap<>();

        @Override public void startMonitoring(Service service) { active.putIfAbsent(service.getId(), service); }
        @Override
        public MonitoringStartResult startAll(List<Service> services) {
            throw new AssertionError("Single-service UI checks should not start a batch");
        }

        @Override public void stopMonitoring(UUID serviceId) { active.remove(serviceId); }
        @Override public void stopAll() { active.clear(); }
        @Override public boolean isMonitoring(UUID serviceId) { return active.containsKey(serviceId); }
    }
}
