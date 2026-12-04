package entity;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static support.Checks.check;
import static support.Checks.expect;
import static support.TestData.service;

/** The invariants that protect configured systems regardless of how they were created. */
public final class ConfigurationDomainChecks {
    public static void main(String[] args) {
        snapshotsCallerOwnedCollections();
        keepsIdentifiersScopedToTheSystem();
        validatesDependencyIdentityAndOwnership();
        supportsDirectedCyclesAndDisconnectedServices();
        rejectsEachInvalidPolicyComponent();
        System.out.println("UC1 configuration domain checks passed");
    }

    private static void snapshotsCallerOwnedCollections() {
        UUID systemId = UUID.randomUUID();
        Service api = service(UUID.randomUUID(), systemId, "API", MonitoringTarget.docker("api"));
        Service database = service(UUID.randomUUID(), systemId, "Database", MonitoringTarget.docker("db"));
        Dependency edge = new Dependency(UUID.randomUUID(), api.getId(), database.getId());
        List<Service> draftServices = new ArrayList<>(List.of(api, database));
        List<Dependency> draftEdges = new ArrayList<>(List.of(edge));

        MonitoredSystem snapshot = new MonitoredSystem(systemId, "Store", "", draftServices, draftEdges);
        draftEdges.clear();
        draftServices.remove(0);

        check(snapshot.getServices().equals(List.of(api, database)), "Changing the caller roster cannot mutate a system");
        check(snapshot.getDependencies().equals(List.of(edge)), "Changing the caller edges cannot mutate a system");
        expect(UnsupportedOperationException.class, () -> snapshot.getServices().remove(0),
                "Callers cannot remove a service through the published roster");
        expect(UnsupportedOperationException.class, () -> snapshot.getDependencies().clear(),
                "Callers cannot remove an edge through the published graph");
    }

    private static void keepsIdentifiersScopedToTheSystem() {
        UUID systemId = UUID.randomUUID();
        UUID sharedId = UUID.randomUUID();
        Service first = service(sharedId, systemId, "API", MonitoringTarget.docker("first"));
        Service renamed = service(sharedId, systemId, "Gateway", MonitoringTarget.docker("second"));
        expect(IllegalArgumentException.class,
                () -> new MonitoredSystem(systemId, "Store", "", List.of(first, renamed), List.of()),
                "Two labels cannot hide a duplicate service ID");

        UUID otherSystemId = UUID.randomUUID();
        Service imported = service(sharedId, otherSystemId, "API", MonitoringTarget.docker("other"));
        expect(IllegalArgumentException.class,
                () -> new MonitoredSystem(systemId, "Store", "", List.of(imported), List.of()),
                "A service carrying another owner cannot be inserted into this roster");

        MonitoredSystem original = new MonitoredSystem(systemId, "Store", "", List.of(first), List.of());
        MonitoredSystem other = new MonitoredSystem(otherSystemId, "Other", "", List.of(imported), List.of());
        check(original.getServices().get(0).getSystemId().equals(systemId)
                        && other.getServices().get(0).getSystemId().equals(otherSystemId),
                "Each independent configuration retains its own service ownership");
    }

    private static void validatesDependencyIdentityAndOwnership() {
        UUID systemId = UUID.randomUUID();
        Service one = service(UUID.randomUUID(), systemId, "One", MonitoringTarget.docker("one"));
        Service two = service(UUID.randomUUID(), systemId, "Two", MonitoringTarget.docker("two"));
        Service three = service(UUID.randomUUID(), systemId, "Three", MonitoringTarget.docker("three"));
        List<Service> roster = List.of(one, two, three);
        UUID edgeId = UUID.randomUUID();
        Dependency first = new Dependency(edgeId, one.getId(), two.getId());
        Dependency differentEdgeSameId = new Dependency(edgeId, two.getId(), three.getId());
        expect(IllegalArgumentException.class,
                () -> new MonitoredSystem(systemId, "Store", "", roster, List.of(first, differentEdgeSameId)),
                "A dependency ID is unique even across different endpoint pairs");

        UUID outside = UUID.randomUUID();
        for (Dependency edge : List.of(new Dependency(UUID.randomUUID(), outside, two.getId()),
                new Dependency(UUID.randomUUID(), one.getId(), outside))) {
            expect(IllegalArgumentException.class,
                    () -> new MonitoredSystem(systemId, "Store", "", roster, List.of(edge)),
                    "Either endpoint outside the roster makes the dependency invalid");
        }
    }

    private static void supportsDirectedCyclesAndDisconnectedServices() {
        UUID systemId = UUID.randomUUID();
        Service one = service(UUID.randomUUID(), systemId, "One", MonitoringTarget.docker("one"));
        Service two = service(UUID.randomUUID(), systemId, "Two", MonitoringTarget.docker("two"));
        Service three = service(UUID.randomUUID(), systemId, "Three", MonitoringTarget.docker("three"));
        Service isolated = service(UUID.randomUUID(), systemId, "Isolated", MonitoringTarget.docker("isolated"));
        List<Dependency> edges = List.of(new Dependency(UUID.randomUUID(), one.getId(), two.getId()),
                new Dependency(UUID.randomUUID(), two.getId(), three.getId()),
                new Dependency(UUID.randomUUID(), three.getId(), one.getId()));
        MonitoredSystem system = new MonitoredSystem(systemId, "Cyclic", "", List.of(one, two, three, isolated),
                edges);

        check(system.getDependencies().equals(edges), "A directed multi-service cycle survives validation");
        check(system.getServices().contains(isolated), "An independently monitored service needs no dependency");
        MonitoredSystem reversed = new MonitoredSystem(systemId, "Bidirectional", "", List.of(one, two),
                List.of(edges.get(0), new Dependency(UUID.randomUUID(), two.getId(), one.getId())));
        check(reversed.getDependencies().size() == 2, "Opposite directions represent different edges");
    }

    private static void rejectsEachInvalidPolicyComponent() {
        Duration positive = Duration.ofNanos(1);
        for (Duration invalid : List.of(Duration.ZERO, Duration.ofNanos(-1))) {
            expect(IllegalArgumentException.class, () -> new MonitoringPolicy(invalid, positive, 1, 1),
                    "A nonpositive interval is invalid even when the timeout is valid");
            expect(IllegalArgumentException.class, () -> new MonitoringPolicy(positive, invalid, 1, 1),
                    "A nonpositive timeout is invalid even when the interval is valid");
        }
        for (int invalid : List.of(0, -1, Integer.MIN_VALUE)) {
            expect(IllegalArgumentException.class, () -> new MonitoringPolicy(positive, positive, invalid, 1),
                    "Failure threshold is validated independently");
            expect(IllegalArgumentException.class, () -> new MonitoringPolicy(positive, positive, 1, invalid),
                    "Recovery threshold is validated independently");
        }
        MonitoringPolicy smallest = new MonitoringPolicy(positive, positive, 1, 1);
        check(smallest.getCheckInterval().equals(positive) && smallest.getTimeout().equals(positive),
                "Positive exact durations at the precision limit are valid");
        check(smallest.getFailureThreshold() == 1 && smallest.getRecoveryThreshold() == 1,
                "A single observation can be configured as each threshold");
    }
}
