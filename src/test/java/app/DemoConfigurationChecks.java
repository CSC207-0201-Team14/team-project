package app;

import data_access.configuration.JsonConfigurationRepository;
import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import entity.Service;
import interface_adapter.investigate_incident.ConfigurationRepositoryReader;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static support.Checks.check;

/** Verifies the bundled UC1 demo configuration without launching Docker or the desktop. */
public final class DemoConfigurationChecks {
    private static final UUID SYSTEM_ID = UUID.fromString("5e17a9c0-4d2b-4c1e-9a10-0d3e5f000001");
    private static final String FILE_NAME = SYSTEM_ID + ".json";

    public static void main(String[] args) throws IOException {
        Path shippedFile = Path.of("demo-system", "sentinel", "systems", FILE_NAME);
        check(Files.isRegularFile(shippedFile), "Run from the repository root with the demo system present");
        Path imported = Files.createTempDirectory("sentinel-demo-import");
        try {
            String originalJson = Files.readString(shippedFile);
            Files.copy(shippedFile, imported.resolve(FILE_NAME));
            JsonConfigurationRepository repository = new JsonConfigurationRepository(imported);
            MonitoredSystem system = verifiesImportedTargetsAndPolicy(repository);
            verifiesDependencyReadAndLocalEdits(repository, system);
            check(Files.readString(shippedFile).equals(originalJson), "A demo edit leaves the checked-in file untouched");
        } finally {
            Files.deleteIfExists(imported.resolve(FILE_NAME));
            Files.deleteIfExists(imported);
        }
        System.out.println("UC1 demo configuration checks passed");
    }

    private static MonitoredSystem verifiesImportedTargetsAndPolicy(JsonConfigurationRepository repository) {
        var loaded = repository.findAll();
        check(loaded.getSkippedFiles().isEmpty() && loaded.getSystems().size() == 1,
                "A fresh import loads exactly the supplied system without warnings");
        MonitoredSystem system = repository.findById(SYSTEM_ID).orElseThrow();
        check(system.getName().equals("Store demo"), "The demo is selectable by the name used in its walkthrough");
        Map<String, Service> services = byName(system);
        check(services.keySet().equals(java.util.Set.of("Inventory", "Orders API", "Store Notices")),
                "The demo offers the three services configured in the walkthrough");
        checkDockerTarget(services.get("Inventory"), "sentinel-demo-inventory");
        checkDockerTarget(services.get("Orders API"), "sentinel-demo-orders");

        var notices = services.get("Store Notices").getMonitoringTarget();
        check(notices.getMethod() == MonitoringTarget.Method.HTTP
                        && notices.getEndpoint().orElseThrow().equals(URI.create("http://127.0.0.1:18082/health")),
                "Store Notices uses the Compose demo's published HTTP endpoint");
        for (Service service : services.values()) {
            var policy = service.getMonitoringPolicy();
            check(service.getSystemId().equals(SYSTEM_ID), "An imported service keeps its system ownership");
            check(policy.getCheckInterval().equals(Duration.ofSeconds(2))
                            && policy.getTimeout().equals(Duration.ofSeconds(1))
                            && policy.getFailureThreshold() == 2 && policy.getRecoveryThreshold() == 2,
                    "Imported policies match the timing and observation counts in the demo instructions");
        }
        return system;
    }

    private static void verifiesDependencyReadAndLocalEdits(JsonConfigurationRepository repository,
                                                              MonitoredSystem initial) {
        ConfigurationRepositoryReader reader = new ConfigurationRepositoryReader(repository);
        MonitoredSystem snapshot = reader.findBySystemId(SYSTEM_ID).orElseThrow().getSystem();
        Map<String, Service> services = byName(snapshot);
        check(snapshot.getDependencies().size() == 1, "The demo publishes exactly one directed dependency");
        Dependency edge = snapshot.getDependencies().get(0);
        check(edge.getDependentServiceId().equals(services.get("Orders API").getId())
                        && edge.getRequiredServiceId().equals(services.get("Inventory").getId()),
                "Investigation reads the Orders to Inventory dependency with its original direction and IDs");

        repository.save(new MonitoredSystem(SYSTEM_ID, "Local Store demo", initial.getDescription(),
                initial.getServices(), List.of(edge)));
        MonitoredSystem revised = reader.findBySystemId(SYSTEM_ID).orElseThrow().getSystem();
        check(revised.getName().equals("Local Store demo") && revised.getDependencies().get(0).getId().equals(edge.getId()),
                "The shared reader sees local edits while dependency identity remains stable");
    }

    private static Map<String, Service> byName(MonitoredSystem system) {
        return system.getServices().stream().collect(Collectors.toMap(Service::getName, Function.identity()));
    }

    private static void checkDockerTarget(Service service, String name) {
        var target = service.getMonitoringTarget();
        check(target.getMethod() == MonitoringTarget.Method.DOCKER
                        && target.getContainerId().orElseThrow().equals(name),
                "The configured Docker identity matches the corresponding Compose container");
    }
}
