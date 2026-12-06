package use_case.monitor_service_health;

import entity.HealthCheckResult;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public final class MonitoringSessionChecks {

    public static void main(String[] args) {
        checksSingleSessionLifecycle();
        startsBatchAndKeepsGoingAfterARejection();
        retriesAfterSingleStartIsRejected();
        System.out.println("MonitoringSessionChecks passed");
    }

    private static void checksSingleSessionLifecycle() {
        Service service = testService();

        AtomicInteger attempts = new AtomicInteger();

        MonitoringInputBoundary monitoring = requestedService -> {
            require(requestedService.getId().equals(service.getId()),
                    "The requested service should be checked");

            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("Simulated check failure");
            }
        };

        FakeScheduler scheduler = new FakeScheduler();
        List<String> errors = new ArrayList<>();

        MonitoringOutputBoundary output = sessionOutput(errors);

        MonitoringSessionInteractor session =
                new MonitoringSessionInteractor(monitoring, scheduler, output);

        session.startMonitoring(service);
        session.startMonitoring(service);

        require(scheduler.tasks.size() == 1,
                "Starting twice should create only one task");

        FakeTask first = scheduler.tasks.get(0);
        require(first.interval.equals(service.getMonitoringPolicy().getCheckInterval()),
                "The task should use the configured interval");

        first.check.run();
        require(errors.equals(List.of(
                        "Monitoring check failed: Simulated check failure"
                )),
                "An unexpected check failure should be reported");

        first.check.run();
        require(attempts.get() == 2,
                "A later check should still run after an error");

        session.stopMonitoring(service.getId());
        require(first.cancelled, "Stopping should cancel the task");

        first.check.run();
        require(attempts.get() == 2,
                "A stopped callback should perform no further checks");

        session.startMonitoring(service);
        require(scheduler.tasks.size() == 2,
                "Restarting should create a new task");

        FakeTask restarted = scheduler.tasks.get(1);

        first.check.run();
        require(attempts.get() == 2,
                "An old callback should remain inactive after restart");

        restarted.check.run();
        require(attempts.get() == 3,
                "The restarted task should perform checks");

        session.stopAll();
        require(restarted.cancelled,
                "Stopping all should cancel the active task");

        restarted.check.run();
        require(attempts.get() == 3,
                "Stopped tasks should remain inactive");

        session.stopMonitoring(service.getId());
        session.stopAll();
    }

    private static void retriesAfterSingleStartIsRejected() {
        Service service = testService();
        AtomicInteger attempts = new AtomicInteger();
        List<Runnable> callbacks = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        MonitoringScheduler scheduler = (check, interval) -> {
            callbacks.add(check);
            if (callbacks.size() == 1) {
                throw new IllegalStateException("Scheduler rejected the request");
            }
            return () -> { };
        };
        MonitoringSessionInteractor session = new MonitoringSessionInteractor(
                ignored -> attempts.incrementAndGet(), scheduler, sessionOutput(errors));
        session.startMonitoring(service);
        require(!session.isMonitoring(service.getId()), "A rejected start must not register an active session");
        require(errors.equals(List.of("Could not start monitoring: Scheduler rejected the request")),
                "A single-service scheduling failure must be reported exactly once");
        callbacks.get(0).run();
        require(attempts.get() == 0, "A callback retained by a rejecting scheduler must be inactive");
        session.startMonitoring(service);
        require(session.isMonitoring(service.getId()) && callbacks.size() == 2,
                "The rejected service can be started again without a duplicate session");
        callbacks.get(0).run();
        callbacks.get(1).run();
        require(attempts.get() == 1, "Only the successfully retried session may perform a check");
        require(errors.size() == 1, "A successful retry must not report a second error");
        session.stopAll();
        callbacks.get(1).run();
        require(attempts.get() == 1, "Stopping the retried session disables its callback");
    }

    private static Service testService() {
        return new Service(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Test service",
                MonitoringTarget.http(URI.create("http://localhost/health")),
                new MonitoringPolicy(
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(2),
                        3,
                        2
                )
        );
    }

    private static MonitoringOutputBoundary sessionOutput(List<String> errors) {
        return new MonitoringOutputBoundary() {
            @Override
            public void presentStartResult(MonitoringStartResult result) {
            }

            @Override
            public void presentCheckResult(HealthCheckResult result) {
                throw new AssertionError(
                        "Check results should come from the single-check use case"
                );
            }

            @Override
            public void presentError(String message) {
                errors.add(message);
            }

            @Override
            public void presentHealth(entity.ServiceHealth health) {
            }
        };
    }

    private static void startsBatchAndKeepsGoingAfterARejection() {
        UUID system = UUID.randomUUID();
        Service alreadyRunning = batchService(system, "Existing", 2);
        Service rejected = batchService(system, "Rejected", 3);
        Service next = batchService(system, "Next", 4);
        Service last = batchService(system, "Last", 5);
        List<UUID> checked = new ArrayList<>();
        List<Duration> scheduled = new ArrayList<>();
        List<Runnable> callbacks = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        MonitoringScheduler scheduler = (check, interval) -> {
            scheduled.add(interval);
            callbacks.add(check);
            if (interval.equals(rejected.getMonitoringPolicy().getCheckInterval())) {
                throw new IllegalStateException("Simulated scheduling failure");
            }
            return () -> { };
        };
        MonitoringOutputBoundary output = new MonitoringOutputBoundary() {
            @Override public void presentStartResult(MonitoringStartResult result) { }
            @Override
            public void presentCheckResult(HealthCheckResult result) { }

            @Override
            public void presentError(String message) {
                errors.add(message);
            }

            @Override
            public void presentHealth(entity.ServiceHealth health) { }
        };
        MonitoringSessionInputBoundary sessions =
                new MonitoringSessionInteractor(service -> checked.add(service.getId()), scheduler, output);

        sessions.startMonitoring(alreadyRunning);
        MonitoringStartResult batch = sessions.startAll(List.of(alreadyRunning, rejected, next, next, last));
        require(batch.getStartedServices().equals(List.of(next, last)),
                "A rejected service must not stop scheduling later services");
        require(batch.getAlreadyRunningCount() == 2 && batch.getFailedCount() == 1,
                "The result distinguishes existing sessions, duplicate IDs and scheduling failures");
        require(batch.getFailures().get(0).getService().getId().equals(rejected.getId())
                        && batch.getFailures().get(0).getReason().equals("Simulated scheduling failure"),
                "The failed target and scheduling reason must survive in the batch result");
        require(scheduled.equals(List.of(Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(4),
                        Duration.ofSeconds(5))),
                "Each successful service is scheduled once, with its own interval");
        require(!sessions.isMonitoring(rejected.getId()) && sessions.isMonitoring(last.getId())
                        && errors.isEmpty(),
                "A rejected service remains stopped and its failure is reported in the batch result");

        callbacks.forEach(Runnable::run);
        require(checked.equals(List.of(alreadyRunning.getId(), next.getId(), last.getId())),
                "A callback retained by a scheduler after it rejects a request must remain inactive");

        MonitoringStartResult repeat = sessions.startAll(List.of(alreadyRunning, next, last));
        require(repeat.getStartedServices().isEmpty() && repeat.getAlreadyRunningCount() == 3
                        && repeat.getFailedCount() == 0 && scheduled.size() == 4,
                "Repeating a fully started batch does not add tasks");
        MonitoringStartResult empty = sessions.startAll(List.of());
        require(empty.getStartedServices().isEmpty() && empty.getAlreadyRunningCount() == 0
                        && empty.getFailedCount() == 0 && scheduled.size() == 4,
                "A batch with no services does not reach the scheduler");
    }

    private static Service batchService(UUID system, String name, long interval) {
        return new Service(UUID.randomUUID(), system, name, MonitoringTarget.docker(name),
                new MonitoringPolicy(Duration.ofSeconds(interval), Duration.ofSeconds(1), 2, 2));
    }

    private static final class FakeScheduler implements MonitoringScheduler {

        private final List<FakeTask> tasks = new ArrayList<>();

        @Override
        public MonitoringTask schedule(Runnable check, Duration interval) {
            FakeTask task = new FakeTask(check, interval);
            tasks.add(task);
            return task;
        }
    }

    private static final class FakeTask implements MonitoringTask {

        private final Runnable check;
        private final Duration interval;
        private boolean cancelled;

        private FakeTask(Runnable check, Duration interval) {
            this.check = check;
            this.interval = interval;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
