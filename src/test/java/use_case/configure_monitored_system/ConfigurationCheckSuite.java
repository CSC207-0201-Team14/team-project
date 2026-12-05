package use_case.configure_monitored_system;

import app.ConfigurationSharingChecks;
import app.DemoConfigurationChecks;
import data_access.configuration.JsonConfigurationFormatChecks;
import data_access.configuration.JsonConfigurationRepositoryChecks;
import entity.ConfigurationDomainChecks;
import interface_adapter.configure_monitored_system.ConfigurationControllerChecks;
import interface_adapter.configure_monitored_system.ConfigurationDraftChecks;
import interface_adapter.configure_monitored_system.ConfigurationPresenterChecks;
import view.ConfigurationEditorChecks;

/** Runs UC1's headless domain, adapter, and integration checks from the repository root. */
public final class ConfigurationCheckSuite {
    private ConfigurationCheckSuite() {
    }

    public static void main(String[] args) throws Exception {
        ConfigurationDomainChecks.main(args);
        ConfigurationInteractorChecks.main(args);
        ConfigurationBoundaryChecks.main(args);
        JsonConfigurationRepositoryChecks.main(args);
        JsonConfigurationFormatChecks.main(args);
        ConfigurationControllerChecks.main(args);
        ConfigurationDraftChecks.main(args);
        ConfigurationPresenterChecks.main(args);
        ConfigurationEditorChecks.main(args);
        ConfigurationSharingChecks.main(args);
        DemoConfigurationChecks.main(args);

        System.out.println("All UC1 checks passed");
    }
}
