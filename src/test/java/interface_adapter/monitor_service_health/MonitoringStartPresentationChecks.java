package interface_adapter.monitor_service_health;

import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import use_case.monitor_service_health.MonitoringSessionInteractor;

import javax.swing.SwingUtilities;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Verifies session -> output boundary -> presenter -> named ViewModel event, without a view reading output data. */
public final class MonitoringStartPresentationChecks {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(MonitoringStartPresentationChecks::publishesBatchSummaryAndReasons);
        publishesOnEdtWithDefaultExecutor();
        System.out.println("MonitoringStartPresentationChecks passed");
    }

    private static void publishesBatchSummaryAndReasons() {
        MonitoringViewModel model = new MonitoringViewModel();
        List<Runnable> uiUpdates = new ArrayList<>();
        MonitoringPresenter presenter = new MonitoringPresenter(model, uiUpdates::add);
        List<String> events = new ArrayList<>();
        model.addPropertyChangeListener(event -> events.add(event.getPropertyName()));
        AtomicBoolean reject = new AtomicBoolean(true);
        MonitoringSessionInteractor sessions = new MonitoringSessionInteractor(unused -> { }, (check, interval) -> {
            if (reject.get() && interval.equals(Duration.ofSeconds(2))) {
                throw new IllegalStateException();
            }
            if (reject.get() && interval.equals(Duration.ofSeconds(3))) {
                throw new IllegalArgumentException("Permission denied");
            }
            return () -> { };
        }, presenter);
        MonitoringController controller = new MonitoringController(unused -> { }, sessions);
        Service existing = service("Existing", 1);
        Service worker = service("Worker", 2);
        Service database = service("Database", 3);
        Service next = service("Next", 4);
        controller.startMonitoring(existing);
        List<Service> batch = List.of(existing, worker, database, next);
        controller.startAll(batch);
        require(uiUpdates.size() == 1 && events.isEmpty() && model.getStartSummary().isEmpty(),
                "The presenter must dispatch one complete start update through its UI executor");
        uiUpdates.remove(0).run();
        require(events.equals(List.of(MonitoringViewModel.START_RESULT)), "A batch publishes one named start event");
        require(model.getStartSummary().equals("1 started, 1 already running, 2 failed to start."),
                "The presenter formats the counts");
        List<String> snapshot = model.getStartFailures();
        require(snapshot.equals(List.of("Worker: IllegalStateException", "Database: Permission denied")),
                "All failed service names and explanations must reach the ViewModel");
        require(sessions.isMonitoring(next.getId()), "Later services still start after scheduling failures");

        reject.set(false);
        controller.startAll(batch);
        require(uiUpdates.size() == 1, "Retrying publishes one update");
        uiUpdates.remove(0).run();
        require(model.getStartSummary().equals("2 started, 2 already running, 0 failed to start.")
                        && model.getStartFailures().isEmpty() && snapshot.size() == 2,
                "A successful retry clears current failures without mutating older snapshots");
        controller.startAll(batch);
        require(uiUpdates.size() == 1, "A fully running batch still publishes one complete summary");
        uiUpdates.remove(0).run();
        require(model.getStartSummary().equals("0 started, 4 already running, 0 failed to start.")
                        && events.size() == 3 && events.stream().allMatch(MonitoringViewModel.START_RESULT::equals),
                "Repeated start requests must publish named events without creating duplicate sessions");
        require(controller.reconcileServices(List.of(existing, worker, database)) == 1,
                "The controller still tracks successfully batch-started services for reconciliation");
        sessions.stopAll();
    }

    private static void publishesOnEdtWithDefaultExecutor() throws Exception {
        MonitoringViewModel model = new MonitoringViewModel();
        CountDownLatch published = new CountDownLatch(1);
        AtomicBoolean edt = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> model.addPropertyChangeListener(event -> {
            if (MonitoringViewModel.START_RESULT.equals(event.getPropertyName())) {
                edt.set(SwingUtilities.isEventDispatchThread());
                published.countDown();
            }
        }));
        MonitoringSessionInteractor sessions = new MonitoringSessionInteractor(unused -> { },
                (check, interval) -> () -> { }, new MonitoringPresenter(model));
        sessions.startAll(List.of());
        require(published.await(5, TimeUnit.SECONDS) && edt.get(), "Default presentation must reach the EDT");
    }

    private static Service service(String name, int interval) {
        return new Service(UUID.randomUUID(), UUID.randomUUID(), name, MonitoringTarget.docker(name),
                new MonitoringPolicy(Duration.ofSeconds(interval), Duration.ofSeconds(1), 2, 2));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
