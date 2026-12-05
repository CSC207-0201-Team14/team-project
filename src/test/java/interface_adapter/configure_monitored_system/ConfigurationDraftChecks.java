package interface_adapter.configure_monitored_system;

import entity.Dependency;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import use_case.configure_monitored_system.ServiceInput;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static support.Checks.check;
import static support.TestData.service;

/** Checks the editable service map without constructing a Swing view. */
public final class ConfigurationDraftChecks {
    public static void main(String[] args) {
        removesIncomingAndOutgoingDependenciesFromTheDraft();
        System.out.println("UC1 configuration draft checks passed");
    }

    private static void removesIncomingAndOutgoingDependenciesFromTheDraft() {
        UUID systemId = UUID.randomUUID();
        var orders = service(UUID.randomUUID(), systemId, "Orders", MonitoringTarget.docker("orders"));
        var inventory = service(UUID.randomUUID(), systemId, "Inventory", MonitoringTarget.docker("inventory"));
        var database = service(UUID.randomUUID(), systemId, "Database", MonitoringTarget.docker("database"));
        var incoming = new Dependency(UUID.randomUUID(), orders.getId(), inventory.getId());
        var outgoing = new Dependency(UUID.randomUUID(), inventory.getId(), database.getId());
        var unrelated = new Dependency(UUID.randomUUID(), orders.getId(), database.getId());
        var saved = new MonitoredSystem(systemId, "Store", "", List.of(orders, inventory, database),
                List.of(incoming, outgoing, unrelated));
        var draft = new ConfigurationDraft(saved);

        check(!draft.isChanged(), "Opening a saved system starts with a clean draft");
        draft.removeService(1);

        check(draft.getServices().stream().map(ServiceInput::getId).collect(Collectors.toList())
                        .equals(List.of(orders.getId(), database.getId())),
                "Removing Inventory preserves the other services and their order");
        check(draft.getDependencies().equals(List.of(unrelated)),
                "Removing Inventory clears its incoming and outgoing edges and preserves unrelated edges");
        check(draft.isChanged(), "Removing a service marks the draft as changed");
        check(saved.getServices().equals(List.of(orders, inventory, database))
                        && saved.getDependencies().equals(List.of(incoming, outgoing, unrelated)),
                "Editing the draft leaves the saved system intact");
    }
}
