package app;

import data_access.configuration.JsonConfigurationRepository;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import entity.Service;
import interface_adapter.configure_monitored_system.ConfigurationController;
import interface_adapter.configure_monitored_system.ConfigurationPresenter;
import interface_adapter.configure_monitored_system.ConfigurationViewModel;
import interface_adapter.investigate_incident.IncidentPresenter;
import interface_adapter.investigate_incident.IncidentViewModel;
import interface_adapter.investigate_incident.InvestigateIncidentController;
import interface_adapter.monitor_service_health.MonitoringController;
import interface_adapter.monitor_service_health.MonitoringPresenter;
import interface_adapter.monitor_service_health.MonitoringViewModel;
import interface_adapter.recover_service.RecoveryController;
import interface_adapter.recover_service.RecoveryViewModel;
import use_case.configure_monitored_system.ConfigurationInput;
import use_case.configure_monitored_system.ConfigurationInteractor;
import use_case.configure_monitored_system.ServiceInput;
import use_case.investigate_incident.FailureInput;
import use_case.investigate_incident.FailureProcessingResult;
import use_case.investigate_incident.IncidentInputBoundary;
import view.ConfigurationView;
import view.IncidentView;
import view.monitor_service_health.MonitoringView;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static support.Checks.check;

public final class ConfigurationSharingChecks {
    public static void main(String[] args) throws Exception {
        Path data = Files.createTempDirectory("sentinel-configuration-sharing");
        JsonConfigurationRepository repository = new JsonConfigurationRepository(data.resolve("systems"));
        UUID existingId = UUID.randomUUID();
        UUID addedId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        repository.save(new MonitoredSystem(existingId, "Existing", "", List.of(), List.of()));
        try (Sentinel app = new Sentinel(data, Clock.systemUTC())) {
            Panels panels = new Panels();
            SwingUtilities.invokeAndWait(() -> panels.wire(app, repository));

            panels.configuration.loadSystems();
            SwingUtilities.invokeAndWait(() -> {
                check(panels.monitorSystems.getItemCount() == 1, "Monitor loads the saved roster");
                check(panels.monitorSystem().getId().equals(existingId), "Monitor loads the saved system ID");
                check(panels.incidentSystems.getItemCount() == 1, "Incidents loads the saved roster");
                check(existingId.equals(panels.incidentRequests.systemId), "Incidents queries the loaded system ID");
            });

            panels.configuration.save(draft(addedId, serviceId, "New system", "API", "250"));
            SwingUtilities.invokeAndWait(() -> {
                check(panels.monitorSystems.getItemCount() == 2 && panels.incidentSystems.getItemCount() == 2,
                        "Saving a new system adds it to both tabs");
                check(panels.monitorSystem().getId().equals(existingId), "Monitor retains its selected system");
                check(panels.incidentSystems.getSelectedIndex() == 0, "Incidents retains its selected system");
                panels.monitorSystems.setSelectedIndex(1);
                panels.incidentSystems.setSelectedIndex(1);
                check(panels.monitorSystem().getId().equals(addedId), "Monitor can select the newly saved system");
                check(panels.monitorService().getId().equals(serviceId), "Monitor receives its saved service");
                check(addedId.equals(panels.incidentRequests.systemId), "Incidents queries the newly saved system ID");
            });

            panels.configuration.save(draft(addedId, serviceId, "Renamed system", "Renamed API", "500"));
            SwingUtilities.invokeAndWait(() -> {
                check(panels.monitorSystems.getItemCount() == 2 && panels.incidentSystems.getItemCount() == 2,
                        "Saving an edit replaces the matching entry in both tabs");
                check(panels.monitorSystem().getId().equals(addedId)
                                && panels.monitorSystem().getName().equals("Renamed system"),
                        "Monitor retains the selected system and displays its new name");
                Service service = panels.monitorService();
                check(service.getId().equals(serviceId) && service.getName().equals("Renamed API")
                                && service.getMonitoringPolicy().getCheckInterval().equals(Duration.ofMillis(500)),
                        "Monitor receives the updated service and check interval with the same service ID");
                check(panels.incidentSystems.getSelectedItem().toString().startsWith("Renamed system ("),
                        "Incidents displays the renamed system without changing its selection");
                panels.incidentSystems.setSelectedIndex(0);
                check(existingId.equals(panels.incidentRequests.systemId), "Incidents retains the untouched system");
                panels.incidentSystems.setSelectedIndex(1);
                check(addedId.equals(panels.incidentRequests.systemId), "Incidents queries the same ID after renaming");
            });
        } finally {
            Files.deleteIfExists(data.resolve("systems").resolve(addedId + ".json"));
            Files.deleteIfExists(data.resolve("systems").resolve(existingId + ".json"));
            Files.deleteIfExists(data.resolve("systems"));
            Files.deleteIfExists(data);
        }
        System.out.println("UC1 configuration sharing checks passed");
    }

    private static ConfigurationInput draft(UUID systemId, UUID serviceId, String systemName, String serviceName,
                                            String interval) {
        ServiceInput service = new ServiceInput(serviceId, serviceName, MonitoringTarget.Method.HTTP,
                "http://localhost:8080/health", interval, "100", "2", "2");
        return new ConfigurationInput(systemId, systemName, "", List.of(service), List.of());
    }

    private static <T extends Component> T find(Container root, Class<T> type,
                                                java.util.function.Predicate<? super T> matches) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component) && matches.test(type.cast(component))) {
                return type.cast(component);
            }
            if (component instanceof Container) {
                T found = find((Container) component, type, matches);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static final class Panels {
        private final IncidentRequests incidentRequests = new IncidentRequests();
        private ConfigurationController configuration;
        private JComboBox<?> monitorSystems;
        private JComboBox<?> monitorServices;
        private JComboBox<?> incidentSystems;

        void wire(Sentinel app, JsonConfigurationRepository repository) {
            ConfigurationViewModel configurationModel = new ConfigurationViewModel();
            new ConfigurationView(configurationModel);
            IncidentViewModel incidentModel = new IncidentViewModel();
            RecoveryViewModel recoveryModel = new RecoveryViewModel();
            // No recovery actions are invoked in this check.
            RecoveryController recoveryController = new RecoveryController(null, recoveryModel,
                    SwingUtilities::invokeLater);
            IncidentView incidents = new IncidentView(incidentModel, recoveryController, recoveryModel);
            incidents.connect(new InvestigateIncidentController(incidentRequests));

            MonitoringViewModel monitorModel = new MonitoringViewModel();
            MonitoringPresenter monitorPresenter = new MonitoringPresenter(monitorModel);
            Sentinel.MonitoringApplication runtime = app.wireMonitoring(
                    monitorPresenter, new IncidentPresenter(incidentModel));
            MonitoringView monitor = new MonitoringView(new MonitoringController(
                    runtime.getChecks(), runtime.getSessions(), monitorPresenter), monitorModel);
            monitorSystems = find(monitor, JComboBox.class, combo -> "monitorSystem".equals(combo.getName()));
            monitorServices = find(monitor, JComboBox.class, combo -> "monitorService".equals(combo.getName()));
            JLabel incidentSystemLabel = find(incidents, JLabel.class, label -> "Monitored system".equals(label.getText()));
            incidentSystems = (JComboBox<?>) incidentSystemLabel.getLabelFor();

            Sentinel.shareConfiguration(configurationModel, incidents, monitor);
            ConfigurationPresenter presenter = new ConfigurationPresenter(configurationModel);
            configuration = new ConfigurationController(new ConfigurationInteractor(repository, presenter), Runnable::run);
        }

        MonitoredSystem monitorSystem() {
            return (MonitoredSystem) monitorSystems.getSelectedItem();
        }

        Service monitorService() {
            return (Service) monitorServices.getSelectedItem();
        }
    }

    private static final class IncidentRequests implements IncidentInputBoundary {
        private UUID systemId;

        @Override
        public void listIncidents(UUID systemId) {
            this.systemId = systemId;
        }

        @Override
        public void openIncident(UUID incidentId) {
            throw new AssertionError("No incident should be opened");
        }

        @Override
        public FailureProcessingResult processFailure(FailureInput input) {
            throw new AssertionError("No failure should be processed");
        }
    }
}
