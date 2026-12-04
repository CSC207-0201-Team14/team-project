package use_case.configure_monitored_system;

import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringPolicy;
import entity.MonitoringTarget;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static support.Checks.check;
import static support.Checks.expect;

/** Validation boundaries and observable ordering of configuration saves. */
public final class ConfigurationBoundaryChecks {
    private static final UUID SYSTEM = UUID.randomUUID();
    private static final UUID API = UUID.randomUUID();
    private static final UUID WORKER = UUID.randomUUID();

    public static void main(String[] args) {
        preservesExactDurationAndThresholdBoundaries();
        rejectsUnrepresentableIntervalsAndTimeouts();
        preservesStructuredHttpEndpoints();
        neverPublishesAnUncommittedEdit();
        copiesDraftAndLoadCollections();
        System.out.println("UC1 configuration boundary checks passed");
    }

    private static void preservesExactDurationAndThresholdBoundaries() {
        Fixture fixture = new Fixture();
        for (String oneNanosecond : List.of("0.000001", "1e-6", " 0.0000010 ")) {
            fixture.input.save(draft("Store", List.of(service(API, "API", "http://localhost/health", oneNanosecond,
                    "9223372036854.775807", " 2147483647 ", "1")), List.of()));
            MonitoringPolicy policy = fixture.repository.findById(SYSTEM).orElseThrow()
                    .getServices().get(0).getMonitoringPolicy();
            check(policy.getCheckInterval().equals(Duration.ofNanos(1)),
                    "Equivalent decimal spellings must round-trip to one nanosecond");
            check(policy.getTimeout().equals(Duration.ofNanos(Long.MAX_VALUE)),
                    "The largest duration representable by the scheduler survives");
            check(policy.getFailureThreshold() == Integer.MAX_VALUE && policy.getRecoveryThreshold() == 1,
                    "The threshold boundaries are preserved without overflow or coercion");
        }
    }

    private static void rejectsUnrepresentableIntervalsAndTimeouts() {
        Fixture fixture = new Fixture();
        fixture.input.save(draft("Saved", List.of(defaultApi()), List.of()));
        MonitoredSystem saved = fixture.repository.findById(SYSTEM).orElseThrow();
        for (String malformed : List.of("0.0000001", "12.0000001", "9223372036854.775808", "NaN", "1,000")) {
            fixture.calls.clear();
            fixture.input.save(draft("Unsaved", List.of(service(API, "API", "http://localhost", malformed,
                    "500", "2", "1")), List.of()));
            check(fixture.calls.equals(List.of("error")) && fixture.output.error.contains("Check interval"),
                    "The invalid interval reports its own field before touching storage");
            fixture.calls.clear();
            fixture.input.save(draft("Unsaved", List.of(service(API, "API", "http://localhost", "500",
                    malformed, "2", "1")), List.of()));
            check(fixture.calls.equals(List.of("error")) && fixture.output.error.contains("Timeout"),
                    "The invalid timeout reports its own field before touching storage");
            check(fixture.repository.findById(SYSTEM).orElseThrow() == saved,
                    "Each rejected conversion leaves the original saved object intact");
        }
    }

    private static void preservesStructuredHttpEndpoints() {
        Fixture fixture = new Fixture();
        for (String url : List.of("http://[::1]:8080/health", "https://localhost:65535/a%2Fb?x=a%26b",
                "HTTPS://localhost/health", "http://localhost")) {
            fixture.input.save(draft("Store", List.of(service(API, "API", " " + url + " ", "1000", "500",
                    "2", "2")), List.of()));
            var endpoint = fixture.repository.findById(SYSTEM).orElseThrow().getServices().get(0)
                    .getMonitoringTarget().getEndpoint().orElseThrow();
            check(endpoint.toString().equals(url), "Valid endpoints retain their URI structure and escaped data");
        }
        fixture.calls.clear();
        fixture.input.save(draft("Store", List.of(service(API, "API", "//localhost/health", "1000", "500",
                "2", "2")), List.of()));
        check(fixture.calls.equals(List.of("error")) && fixture.output.error.contains("API"),
                "An endpoint without a scheme identifies the invalid service");
    }

    private static void neverPublishesAnUncommittedEdit() {
        Fixture fixture = new Fixture();
        fixture.input.save(draft("Before", List.of(defaultApi()), List.of()));
        MonitoredSystem before = fixture.repository.findById(SYSTEM).orElseThrow();
        check(fixture.calls.equals(List.of("save", "saved")), "The repository writes before success is published");
        check(fixture.output.saved == before, "The presenter sees the exact saved snapshot");

        ConfigurationInput edit = draft("After", List.of(defaultApi()), List.of());
        fixture.calls.clear();
        fixture.repository.failWrites = true;
        fixture.input.save(edit);
        check(fixture.calls.equals(List.of("save", "error")), "A failed write publishes only an error");
        check(fixture.repository.findById(SYSTEM).orElseThrow() == before, "A failed write preserves the original");
        fixture.input.loadSystems();
        check(fixture.output.loaded.getSystems().equals(List.of(before)), "Reload reads the original after failure");

        fixture.calls.clear();
        fixture.repository.failWrites = false;
        fixture.input.save(edit);
        check(fixture.calls.equals(List.of("save", "saved")), "Retry publishes only after storage succeeds");
        check(fixture.output.saved.getId().equals(before.getId()) && fixture.output.saved.getName().equals("After"),
                "The retried draft preserves identity and replaces the configuration");
    }

    private static void copiesDraftAndLoadCollections() {
        Fixture fixture = new Fixture();
        ServiceInput worker = service(WORKER, "Worker", "http://localhost/worker", "500", "200", "3", "2");
        Dependency edge = new Dependency(UUID.randomUUID(), API, WORKER);
        List<ServiceInput> services = new ArrayList<>(List.of(defaultApi(), worker));
        List<Dependency> dependencies = new ArrayList<>(List.of(edge));
        ConfigurationInput copy = draft("Before mutation", services, dependencies);
        services.clear();
        dependencies.clear();
        fixture.input.save(copy);
        check(fixture.output.saved.getServices().size() == 2 && fixture.output.saved.getDependencies().equals(List.of(edge)),
                "A queued save owns a snapshot of its draft lists");

        List<MonitoredSystem> systems = new ArrayList<>(List.of(fixture.output.saved));
        List<String> skipped = new ArrayList<>(List.of("corrupt.json"));
        ConfigurationLoadResult loaded = new ConfigurationLoadResult(systems, skipped);
        systems.clear();
        skipped.clear();
        check(loaded.getSystems().equals(List.of(fixture.output.saved))
                        && loaded.getSkippedFiles().equals(List.of("corrupt.json")),
                "Load output snapshots both payload lists");
        expect(UnsupportedOperationException.class, () -> loaded.getSystems().clear(),
                "Observers cannot mutate loaded systems");
        expect(UnsupportedOperationException.class, () -> loaded.getSkippedFiles().clear(),
                "Observers cannot mutate diagnostics");
    }

    private static ServiceInput defaultApi() {
        return service(API, "API", "https://localhost/health", "500", "100", "2", "1");
    }

    private static ServiceInput service(UUID id, String name, String url, String interval, String timeout,
                                        String failure, String recovery) {
        return new ServiceInput(id, name, MonitoringTarget.Method.HTTP, url, interval, timeout, failure, recovery);
    }

    private static ConfigurationInput draft(String name, List<ServiceInput> services, List<Dependency> dependencies) {
        return new ConfigurationInput(SYSTEM, name, "", services, dependencies);
    }

    private static final class Fixture {
        private final List<String> calls = new ArrayList<>();
        private final RecordingRepository repository = new RecordingRepository(calls);
        private final RecordingOutput output = new RecordingOutput(calls);
        private final ConfigurationInputBoundary input = new ConfigurationInteractor(repository, output);
    }

    private static final class RecordingRepository implements ConfigurationRepository {
        private final List<String> calls;
        private final Map<UUID, MonitoredSystem> systems = new LinkedHashMap<>();
        private boolean failWrites;

        RecordingRepository(List<String> calls) {
            this.calls = calls;
        }

        @Override
        public ConfigurationLoadResult findAll() {
            calls.add("load");
            return new ConfigurationLoadResult(List.copyOf(systems.values()), List.of());
        }

        @Override
        public Optional<MonitoredSystem> findById(UUID id) {
            return Optional.ofNullable(systems.get(id));
        }

        @Override
        public void save(MonitoredSystem system) {
            calls.add("save");
            if (failWrites) {
                throw new ConfigurationStoreException("Test write failure", new IllegalStateException());
            }
            systems.put(system.getId(), system);
        }
    }

    private static final class RecordingOutput implements ConfigurationOutputBoundary {
        private final List<String> calls;
        private MonitoredSystem saved;
        private ConfigurationLoadResult loaded;
        private String error;

        RecordingOutput(List<String> calls) {
            this.calls = calls;
        }

        @Override
        public void presentSystems(ConfigurationLoadResult result) {
            calls.add("loaded");
            loaded = result;
        }

        @Override
        public void presentSaved(MonitoredSystem system) {
            calls.add("saved");
            saved = system;
        }

        @Override
        public void presentError(String message) {
            calls.add("error");
            error = message;
        }
    }
}
