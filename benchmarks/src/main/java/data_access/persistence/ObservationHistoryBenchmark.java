package data_access.persistence;

import entity.HealthCheckResult;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;
import entity.Service;
import entity.ServiceHealth;
import use_case.monitor_service_health.MonitoringInteractor;
import use_case.monitor_service_health.MonitoringOutputBoundary;
import use_case.monitor_service_health.MonitoringStartResult;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Optional real-JSON benchmark. Compiled and run separately from the regression checks. */
public final class ObservationHistoryBenchmark {
    private static final Instant END = Instant.parse("2026-11-29T12:00:00Z");

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "history-performance-");
        try {
            // Three services, one observation every two seconds: 270 and 5,400 initial records.
            System.out.println("Dataset | Records | First range read ms | Warm range median/p95 ms | UC2 check median/p95 ms");
            run(root.resolve("three-minutes"), "3 minutes", 90);
            run(root.resolve("one-hour"), "1 hour", 1800);
        } finally {
            List<Path> paths;
            try (Stream<Path> walk = Files.walk(root)) {
                paths = walk.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
            }
            for (Path path : paths) {
                Files.delete(path);
            }
        }
        System.out.println("ObservationHistoryBenchmark completed");
    }

    private static void run(Path directory, String label, int perService) {
        JsonObservationStore store = new JsonObservationStore(directory);
        List<Service> services = new ArrayList<>();
        HealthCheckResult oldest = null;
        for (int serviceNumber = 0; serviceNumber < 3; serviceNumber++) {
            Service service = new Service(UUID.randomUUID(), UUID.randomUUID(), "API " + serviceNumber,
                    MonitoringTarget.http(URI.create("http://localhost/health")),
                    new MonitoringPolicy(Duration.ofSeconds(2), Duration.ofSeconds(1), 3, 2));
            services.add(service);
            for (int i = 0; i < perService; i++) {
                HealthCheckResult observation = observation(service.getId(), END.minusSeconds((perService - 1L - i) * 2));
                store.save(observation);
                if (oldest == null) {
                    oldest = observation;
                }
            }
        }
        long firstStart = System.nanoTime();
        readWindow(store, services.get(0));
        long firstRead = System.nanoTime() - firstStart;
        for (int i = 0; i < 30; i++) {
            readWindow(store, services.get(i % 3));
        }
        long[] reads = new long[90];
        for (int i = 0; i < reads.length; i++) {
            long start = System.nanoTime();
            readWindow(store, services.get(i % 3));
            reads[i] = System.nanoTime() - start;
        }

        Map<UUID, Instant> nextTime = new HashMap<>();
        MonitoringInteractor interactor = new MonitoringInteractor(service -> {
            Instant next = nextTime.getOrDefault(service.getId(), END).plusSeconds(2);
            nextTime.put(service.getId(), next);
            return observation(service.getId(), next);
        }, store, new MonitoringOutputBoundary() {
            @Override public void presentStartResult(MonitoringStartResult result) { }
            @Override public void presentCheckResult(HealthCheckResult result) { }
            @Override public void presentHealth(ServiceHealth health) { }
            @Override public void presentError(String message) { throw new AssertionError(message); }
        }, event -> true);
        // Exclude initial service replay and JVM warm-up from steady polling measurements.
        for (int i = 0; i < 30; i++) {
            interactor.checkOnce(services.get(i % 3));
        }
        long[] checks = new long[90];
        for (int i = 0; i < checks.length; i++) {
            long start = System.nanoTime();
            interactor.checkOnce(services.get(i % 3));
            checks[i] = System.nanoTime() - start;
        }
        if (!store.findByIds(Set.of(oldest.getServiceId()), Set.of(oldest.getId())).containsKey(oldest.getId())
                || !new JsonObservationStore(directory).findByIds(Set.of(oldest.getServiceId()),
                        Set.of(oldest.getId())).containsKey(oldest.getId())) {
            throw new AssertionError("Old evidence must remain loadable by ID, including after restart");
        }
        Arrays.sort(reads);
        Arrays.sort(checks);
        System.out.printf(Locale.ROOT, "%s | %d | %.3f | %.3f / %.3f | %.3f / %.3f%n", label,
                perService * 3, firstRead / 1_000_000.0, median(reads), p95(reads), median(checks), p95(checks));
    }

    private static void readWindow(JsonObservationStore store, Service service) {
        if (store.findByServiceIdBetween(service.getId(), END.minusSeconds(60), END).size() != 31) {
            throw new AssertionError("The same inclusive 60-second window must return exactly 31 observations");
        }
    }

    private static double median(long[] samples) {
        return (samples[samples.length / 2 - 1] / 2.0 + samples[samples.length / 2] / 2.0) / 1_000_000.0;
    }

    private static double p95(long[] samples) {
        return samples[(int) Math.ceil(samples.length * 0.95) - 1] / 1_000_000.0;
    }

    private static HealthCheckResult observation(UUID serviceId, Instant at) {
        return new HealthCheckResult(UUID.randomUUID(), serviceId, at, HealthCheckResult.Outcome.PASS,
                OptionalLong.of(1), "HTTP 200");
    }
}
