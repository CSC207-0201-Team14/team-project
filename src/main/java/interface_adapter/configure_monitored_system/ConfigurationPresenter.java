package interface_adapter.configure_monitored_system;

import entity.MonitoredSystem;
import use_case.configure_monitored_system.ConfigurationLoadResult;
import use_case.configure_monitored_system.ConfigurationOutputBoundary;

import javax.swing.SwingUtilities;
import java.util.Objects;
import java.util.concurrent.Executor;

/** Publishes configuration results through the view model on the UI executor. */
public final class ConfigurationPresenter implements ConfigurationOutputBoundary {
    private final ConfigurationViewModel viewModel;
    private final Executor uiExecutor;

    public ConfigurationPresenter(ConfigurationViewModel viewModel) {
        this(viewModel, SwingUtilities::invokeLater);
    }

    public ConfigurationPresenter(ConfigurationViewModel viewModel, Executor uiExecutor) {
        this.viewModel = Objects.requireNonNull(viewModel, "viewModel");
        this.uiExecutor = Objects.requireNonNull(uiExecutor, "uiExecutor");
    }

    @Override
    public void presentSystems(ConfigurationLoadResult result) {
        uiExecutor.execute(() -> viewModel.showSystems(result));
    }

    @Override
    public void presentSaved(MonitoredSystem system) {
        uiExecutor.execute(() -> viewModel.showSaved(system));
    }

    @Override
    public void presentError(String message) {
        uiExecutor.execute(() -> viewModel.showError(message));
    }
}
