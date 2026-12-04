package interface_adapter.monitor_service_health;

import entity.HealthCheckResult;
import use_case.monitor_service_health.MonitoringOutputBoundary;

import javax.swing.SwingUtilities;
import java.util.Objects;
import java.util.concurrent.Executor;

import entity.ServiceHealth;

public final class MonitoringPresenter implements MonitoringOutputBoundary {

    private final MonitoringViewModel viewModel;
    private final Executor uiExecutor;

    public MonitoringPresenter(MonitoringViewModel viewModel) {
        this(viewModel, SwingUtilities::invokeLater);
    }

    public MonitoringPresenter(MonitoringViewModel viewModel, Executor uiExecutor) {
        this.viewModel = Objects.requireNonNull(viewModel, "viewModel");
        this.uiExecutor = Objects.requireNonNull(uiExecutor, "uiExecutor");
    }

    @Override
    public void presentCheckResult(HealthCheckResult result) {
        Objects.requireNonNull(result, "result");

        uiExecutor.execute(() -> viewModel.showResult(result));
    }

    @Override
    public void presentError(String message) {
        Objects.requireNonNull(message, "message");

        uiExecutor.execute(() -> viewModel.showError(message));
    }

    @Override
    public void presentHealth(ServiceHealth health) {
        Objects.requireNonNull(health, "health");

        uiExecutor.execute(() -> viewModel.showHealth(health));
    }
}