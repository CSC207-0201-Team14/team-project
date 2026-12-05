package interface_adapter.monitor_service_health;

import data_access.persistence.InMemoryObservationStore;
import entity.HealthCheckResult;
import entity.HealthStatus;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import use_case.monitor_service_health.MonitoringInteractor;
import use_case.monitor_service_health.MonitoringSessionInteractor;
import use_case.monitor_service_health.ObservationStore;

import javax.swing.SwingUtilities;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises Controller -> Interactor -> Presenter -> ViewModel with failing one-off and scheduled checks. */
public final class MonitoringErrorRoutingChecks {
    public static void main(String[] args) throws Exception {
        for (boolean scheduled : List.of(false, true)) {
            routesFailureAndAllowsNextCheck(scheduled, false);
            routesFailureAndAllowsNextCheck(scheduled, true);
            routesFailureAndAllowsNextCheck(scheduled, false, null);
            routesFailureAndAllowsNextCheck(scheduled, false, "   ");
        }
        System.out.println("MonitoringErrorRoutingChecks passed");
    }

    private static void routesFailureAndAllowsNextCheck(boolean scheduled, boolean historyFailure) throws Exception {
        routesFailureAndAllowsNextCheck(scheduled, historyFailure, "checker failed");
    }

    private static void routesFailureAndAllowsNextCheck(boolean scheduled, boolean historyFailure,
                                                       String checkerMessage) throws Exception {
        Service service = new Service(UUID.randomUUID(), UUID.randomUUID(), "Test API",
                MonitoringTarget.http(URI.create("http://localhost/health")),
                new MonitoringPolicy(Duration.ofSeconds(2), Duration.ofSeconds(1), 2, 1));
        MonitoringViewModel model = new MonitoringViewModel();
        MonitoringPresenter presenter = new MonitoringPresenter(model);
        CountDownLatch error = new CountDownLatch(1);
        CountDownLatch healthy = new CountDownLatch(1);
        AtomicInteger errorEvents = new AtomicInteger();
        observeEvents(model, service, error, healthy, errorEvents);
        InMemoryObservationStore backing = new InMemoryObservationStore();
        AtomicInteger reads = new AtomicInteger();
        ObservationStore store = new ObservationStore() {
            @Override public void save(HealthCheckResult result) { backing.save(result); }
            @Override public List<HealthCheckResult> findByServiceId(UUID id) {
                if (historyFailure && reads.getAndIncrement() == 0) {
                    throw new IllegalStateException("history lookup failed");
                }
                return backing.findByServiceId(id);
            }
        };
        AtomicInteger attempts = new AtomicInteger();
        MonitoringInteractor interactor = new MonitoringInteractor(selected -> {
            require(!SwingUtilities.isEventDispatchThread(), "Health checks must run away from the EDT");
            int attempt = attempts.incrementAndGet();
            if (!historyFailure && attempt == 1) {
                throw new IllegalStateException(checkerMessage);
            }
            return new HealthCheckResult(UUID.randomUUID(), selected.getId(),
                    Instant.parse("2026-12-04T12:00:00Z").plusSeconds(attempt),
                    HealthCheckResult.Outcome.PASS, OptionalLong.of(1), "HTTP 200");
        }, store, presenter, event -> true);
        AtomicReference<Runnable> callback = new AtomicReference<>();
        MonitoringSessionInteractor sessions = new MonitoringSessionInteractor(interactor, (check, interval) -> {
            callback.set(check);
            return () -> { };
        }, presenter);
        MonitoringController controller = new MonitoringController(interactor, sessions);
        ExecutorService schedulerThread = Executors.newSingleThreadExecutor();
        try {
            if (scheduled) {
                sessions.startMonitoring(service);
            }
            runCheck(scheduled, callback.get(), schedulerThread, controller, service);
            require(error.await(5, TimeUnit.SECONDS), "A failed check must publish a ViewModel error");
            SwingUtilities.invokeAndWait(() -> {
                require(errorEvents.get() == 1, "One failure must produce one error event");
                require(model.getErrorMessage().equals("Check could not complete: "
                        + (historyFailure ? "history lookup failed"
                            : checkerMessage == null || checkerMessage.isBlank() ? "IllegalStateException"
                            : checkerMessage)),
                        "The interactor must preserve the failure explanation");
                require(model.getResults().size() == (historyFailure ? 1 : 0),
                        "A thrown checker must not invent an observation; saved results survive a read failure");
                require(model.getHealthStatus() == HealthStatus.UNKNOWN,
                        "A failed check must not invent healthy state");
            });
            runCheck(scheduled, callback.get(), schedulerThread, controller, service);
            require(healthy.await(5, TimeUnit.SECONDS), "The next successful check must still publish health");
            SwingUtilities.invokeAndWait(() -> {
                require(model.getHealthStatus() == HealthStatus.HEALTHY, "A later check can recover");
                require(model.getResults().size() == (historyFailure ? 2 : 1), "Only real observations are shown");
                require(errorEvents.get() == 1, "The scheduled fallback must not duplicate the error");
            });
            require(!scheduled || sessions.isMonitoring(service.getId()), "A failure must not cancel the session");
        } finally {
            sessions.stopAll();
            schedulerThread.shutdownNow();
        }
    }

    private static void observeEvents(MonitoringViewModel model, Service service, CountDownLatch error,
                                      CountDownLatch healthy, AtomicInteger errorEvents) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model.selectService(service.getId());
            model.addPropertyChangeListener(event -> {
                require(SwingUtilities.isEventDispatchThread(), "Presenter updates must reach the EDT");
                if (MonitoringViewModel.ERROR.equals(event.getPropertyName())) {
                    errorEvents.incrementAndGet();
                    error.countDown();
                }
                if (MonitoringViewModel.HEALTH.equals(event.getPropertyName())) {
                    healthy.countDown();
                }
            });
        });
    }

    private static void runCheck(boolean scheduled, Runnable callback, ExecutorService schedulerThread,
                                 MonitoringController controller, Service service) throws Exception {
        if (scheduled) {
            schedulerThread.submit(callback).get(5, TimeUnit.SECONDS);
        } else {
            SwingUtilities.invokeAndWait(() -> controller.checkOnce(service));
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
