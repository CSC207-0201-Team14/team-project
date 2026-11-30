package data_access.persistence;

import entity.HealthCheckResult;
import use_case.monitor_service_health.ObservationStoreException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Checks index isolation, inclusive ranges, evidence retention and corruption reporting. */
public final class ObservationHistoryIndexChecks {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "history-index-");
        try {
            UUID service = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            Instant time = Instant.parse("2026-11-29T12:00:00Z");
            JsonObservationStore store = new JsonObservationStore(root);
            HealthCheckResult old = result(service, time.minusSeconds(3600));
            HealthCheckResult first = result(service, time);
            HealthCheckResult last = result(service, time.plusSeconds(2));
            HealthCheckResult unrelated = result(other, time);
            store.save(last);
            store.save(old);
            store.save(first);
            store.save(unrelated);
            require(store.findByServiceIdBetween(service, time, time.plusSeconds(2)).size() == 2,
                    "Both range boundaries are inclusive");
            require(store.findByServiceIdBetween(service, time.plusNanos(1), time.plusSeconds(2)).size() == 1,
                    "Older observations are excluded without rounding timestamps");
            Files.writeString(root.resolve(unrelated.getId() + ".json"), "{broken");
            require(store.findByServiceId(service).size() == 3,
                    "An indexed service read must not open another service's records");
            expectFailure(() -> store.findByServiceId(other), "Selected corrupt records still fail");
            HealthCheckResult middle = result(service, time.plusSeconds(1));
            store.save(middle);
            List<HealthCheckResult> snapshot = store.findByServiceIdBetween(service, time, time.plusSeconds(2));
            require(snapshot.get(1).getId().equals(middle.getId()), "Late writes update the ordered index");
            store.save(middle);
            require(store.findByServiceId(service).size() == 4, "Identical saves do not duplicate index entries");
            require(store.findByIds(Set.of(service), Set.of(old.getId())).containsKey(old.getId()),
                    "Evidence outside a history query remains available by ID");
            Files.delete(root.resolve(first.getId() + ".json"));
            expectFailure(() -> store.findByServiceIdBetween(service, time, time),
                    "A missing indexed record must not silently shorten history");
            require(snapshot.size() == 3, "Previously returned snapshots remain independent");
            expectFailure(() -> new JsonObservationStore(root).findByServiceId(service),
                    "Reopening validates all existing files instead of hiding corruption");
        } finally {
            List<Path> paths;
            try (Stream<Path> walk = Files.walk(root)) {
                paths = walk.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
            }
            for (Path path : paths) {
                Files.delete(path);
            }
        }
        System.out.println("ObservationHistoryIndexChecks passed");
    }

    private static HealthCheckResult result(UUID service, Instant time) {
        return new HealthCheckResult(UUID.randomUUID(), service, time, HealthCheckResult.Outcome.PASS,
                OptionalLong.of(1), "HTTP 200");
    }

    private static void expectFailure(Runnable action, String message) {
        try {
            action.run();
        } catch (ObservationStoreException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
