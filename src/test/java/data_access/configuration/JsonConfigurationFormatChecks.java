package data_access.configuration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import entity.Service;
import use_case.configure_monitored_system.ConfigurationStoreException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static support.Checks.check;
import static support.TestData.service;

/** Exercises strict JSON decoding separately from the write and reload checks. */
public final class JsonConfigurationFormatChecks {
    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("sentinel-configuration-format");
        try {
            rejectsMalformedDocuments(root.resolve("syntax"));
            rejectsInvalidFieldTypesAndValues(root.resolve("schema"));
            rejectsInconsistentServiceAndDependencyData(root.resolve("graph"));
            verifiesDiskIdentityAndRecoversAfterRepair(root.resolve("repair"));
            sortsNamesAndIdsDeterministically(root.resolve("order"));
        } finally {
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                    Files.delete(path);
                }
            }
        }
        System.out.println("UC1 configuration JSON format checks passed");
    }

    private static void rejectsMalformedDocuments(Path directory) throws IOException {
        Fixture fixture = new Fixture(directory);
        String valid = fixture.validJson.toString();
        for (String document : List.of("", "null", "[]", valid + " {}", "// comment\n" + valid,
                valid.substring(0, valid.length() - 1) + ",}", "{'id': 'not strict JSON'}")) {
            fixture.expectRejected(document, "strict JSON syntax");
        }
    }

    private static void rejectsInvalidFieldTypesAndValues(Path directory) throws IOException {
        Fixture fixture = new Fixture(directory);
        fixture.rejectChange(document -> document.remove("description"), "required description");
        fixture.rejectChange(document -> document.addProperty("name", 42), "name must be text");
        fixture.rejectChange(document -> document.addProperty("name", " "), "name must contain text");
        fixture.rejectChange(document -> document.add("services", new JsonObject()), "services must be an array");
        fixture.rejectChange(document -> document.add("dependencies", new JsonObject()), "dependencies must be an array");

        fixture.rejectChange(document -> firstService(document).addProperty("method", "TCP"), "unsupported method");
        fixture.rejectChange(document -> firstService(document).addProperty("target", false), "target must be text");
        fixture.rejectChange(document -> firstService(document).addProperty("interval", 30), "duration must be text");
        fixture.rejectChange(document -> firstService(document).addProperty("interval", "500 milliseconds"),
                "durations use ISO-8601 text");
        fixture.rejectChange(document -> firstService(document).addProperty("timeout", "PT0S"), "positive timeout");
        fixture.rejectChange(document -> firstService(document).addProperty("failureThreshold", "2"), "numeric threshold");
        fixture.rejectChange(document -> firstService(document).addProperty("failureThreshold", 2.5), "exact integer");
        fixture.rejectChange(document -> firstService(document).addProperty("recoveryThreshold", 2147483648L),
                "threshold fits the domain integer");
        fixture.rejectChange(document -> firstService(document).addProperty("recoveryThreshold", -1),
                "positive recovery threshold");
    }

    private static void rejectsInconsistentServiceAndDependencyData(Path directory) throws IOException {
        Fixture fixture = new Fixture(directory);
        fixture.rejectChange(document -> firstService(document).addProperty("id", "not-a-uuid"),
                "service identity must be a valid UUID");
        fixture.rejectChange(document -> {
            JsonObject second = document.getAsJsonArray("services").get(1).getAsJsonObject();
            second.addProperty("id", firstService(document).get("id").getAsString());
        }, "duplicate service identity is rejected on load");
        fixture.rejectChange(document -> {
            JsonObject second = document.getAsJsonArray("services").get(1).getAsJsonObject();
            second.addProperty("name", " aPi ");
        }, "case variants cannot hide duplicate service names");
        fixture.rejectChange(document -> document.getAsJsonArray("services").remove(1),
                "importing a missing required service cannot leave a dangling edge");
        fixture.rejectChange(document -> firstDependency(document).addProperty("dependentServiceId",
                firstDependency(document).get("requiredServiceId").getAsString()), "self-dependency");
        fixture.rejectChange(document -> document.getAsJsonArray("dependencies").add(firstDependency(document).deepCopy()),
                "duplicate dependency with otherwise valid endpoints");
    }

    private static void verifiesDiskIdentityAndRecoversAfterRepair(Path directory) throws IOException {
        Fixture fixture = new Fixture(directory);
        fixture.rejectChange(document -> document.addProperty("id", fixture.sibling.getId().toString()),
                "a copied document cannot impersonate the system named by the destination file");
        Files.writeString(fixture.file, fixture.validJson.toString());
        var restored = fixture.repository.findAll();
        check(restored.getSkippedFiles().isEmpty() && restored.getSystems().size() == 2,
                "A repaired file reappears without restarting or rewriting its sibling");
        MonitoredSystem repaired = fixture.repository.findById(fixture.systemId).orElseThrow();
        check(repaired.getServices().size() == 2 && repaired.getDependencies().size() == 1,
                "Repair restores the entire roster and dependency graph");

        Files.delete(fixture.file);
        check(fixture.repository.findById(fixture.systemId).isEmpty(), "A removed file is reported as missing");
        check(fixture.repository.findAll().getSkippedFiles().isEmpty(), "A removed file is no longer a diagnostic");
    }

    private static void sortsNamesAndIdsDeterministically(Path directory) {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID third = UUID.fromString("00000000-0000-0000-0000-000000000003");
        JsonConfigurationRepository writer = new JsonConfigurationRepository(directory);
        writer.save(new MonitoredSystem(third, "Zebra", "", List.of(), List.of()));
        writer.save(new MonitoredSystem(second, "API", "", List.of(), List.of()));
        writer.save(new MonitoredSystem(first, "api", "", List.of(), List.of()));
        JsonConfigurationRepository reader = new JsonConfigurationRepository(directory);
        check(ids(reader).equals(List.of(first, second, third)),
                "Case-insensitive name ties are ordered by UUID, independent of insertion order");
        writer.save(new MonitoredSystem(third, "Aardvark", "", List.of(), List.of()));
        check(ids(reader).equals(List.of(third, first, second)), "Reload uses the saved name's new sort position");
    }

    private static List<UUID> ids(JsonConfigurationRepository repository) {
        return repository.findAll().getSystems().stream().map(MonitoredSystem::getId).collect(Collectors.toList());
    }

    private static JsonObject firstService(JsonObject document) {
        return document.getAsJsonArray("services").get(0).getAsJsonObject();
    }

    private static JsonObject firstDependency(JsonObject document) {
        return document.getAsJsonArray("dependencies").get(0).getAsJsonObject();
    }

    private static final class Fixture {
        private final UUID systemId = UUID.randomUUID();
        private final MonitoredSystem sibling =
                new MonitoredSystem(UUID.randomUUID(), "Untouched", "", List.of(), List.of());
        private final JsonConfigurationRepository repository;
        private final Path file;
        private final JsonObject validJson;
        private final String siblingJson;

        Fixture(Path directory) throws IOException {
            repository = new JsonConfigurationRepository(directory);
            Service api = service(UUID.randomUUID(), systemId, "API", MonitoringTarget.docker("api"));
            Service db = service(UUID.randomUUID(), systemId, "Database", MonitoringTarget.docker("db"));
            Dependency edge = new Dependency(UUID.randomUUID(), api.getId(), db.getId());
            repository.save(new MonitoredSystem(systemId, "Store", "", List.of(api, db), List.of(edge)));
            repository.save(sibling);
            file = directory.resolve(systemId + ".json");
            validJson = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            siblingJson = Files.readString(directory.resolve(sibling.getId() + ".json"));
        }

        void rejectChange(Consumer<JsonObject> mutation, String reason) throws IOException {
            JsonObject copy = validJson.deepCopy();
            mutation.accept(copy);
            expectRejected(copy.toString(), reason);
        }

        void expectRejected(String document, String reason) throws IOException {
            Files.writeString(file, document);
            try {
                repository.findById(systemId);
                throw new AssertionError("Direct read accepted invalid data: " + reason);
            } catch (ConfigurationStoreException error) {
                check(error.getMessage().contains(file.getFileName().toString()) && error.getCause() != null,
                        "Direct read diagnoses the affected file and preserves the parse or validation error");
            }
            var listed = repository.findAll();
            check(listed.getSystems().size() == 1 && listed.getSystems().get(0).getId().equals(sibling.getId()),
                    "A rejected configuration must not hide a readable sibling");
            check(listed.getSkippedFiles().equals(List.of(file.getFileName().toString())),
                    "Roster load reports the precise file it skipped");
            check(Files.readString(file).equals(document), "Reading corrupt data leaves it available for repair");
            check(Files.readString(file.resolveSibling(sibling.getId() + ".json")).equals(siblingJson),
                    "Decoding a corrupt system does not modify a different system");
        }
    }
}
