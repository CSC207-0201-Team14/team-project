package interface_adapter.recover_service;

import entity.IncidentRecoveryRecord;
import use_case.recover_service.ManualRecoveryGuidance;
import use_case.recover_service.RecoveryAttemptResult;
import use_case.recover_service.RecoveryOutputBoundary;
import use_case.recover_service.RecoveryProposal;
import use_case.recover_service.ResolutionResult;
import use_case.recover_service.VerificationResult;

import javax.swing.SwingUtilities;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Formats recovery output for the shared view model. Lines from one request accumulate in the model and are
 * published once, on the EDT, when the interactor reports that the request is complete.
 */
public final class RecoveryPresenter implements RecoveryOutputBoundary {
    private final RecoveryViewModel model;
    private final Executor uiThread;

    public RecoveryPresenter(RecoveryViewModel model) {
        this(model, SwingUtilities::invokeLater);
    }

    public RecoveryPresenter(RecoveryViewModel model, Executor uiThread) {
        this.model = Objects.requireNonNull(model, "model");
        this.uiThread = Objects.requireNonNull(uiThread, "uiThread");
    }

    @Override
    public void presentPreview(RecoveryProposal current) {
        model.append(current.getServiceName() + " (" + current.getContainerId() + "): " + current.getState());
        model.append(current.getTargetHealth().getExplanation());
        model.append(current.getDecision().getExplanation());
        current.getManualSteps().forEach(model::append);
        if (current.getDecision().isSupported()) {
            String operation = current.getDecision().getOperation().orElseThrow().name().toLowerCase(Locale.ROOT);
            model.append("Click Confirm operation to " + operation + " the container."
                    + " Verification starts automatically when the operation succeeds.");
            model.setPendingProposal(current);
        }
    }

    @Override
    public void presentAttempt(RecoveryAttemptResult result) {
        model.append(result.getAttempt().getMessage());
    }

    @Override
    public void presentManualSteps(ManualRecoveryGuidance guidance) {
        model.append(guidance.getReason());
        guidance.getNextSteps().forEach(model::append);
        model.append("After fixing the service yourself, click I applied a manual fix.");
    }

    @Override
    public void presentVerification(VerificationResult result) {
        model.append("Verifying since " + result.getVerificationStartedAt());
        result.getRemainingServices().forEach(service -> model.append("Service " + service.getServiceName()
                + " — " + service.getConsecutivePasses() + "/" + service.getRequiredPasses()
                + " passing checks. " + service.getExplanation()));
        if (result.getStatus() == VerificationResult.Status.PENDING) {
            model.append("Keep monitoring active. When more checks arrive, click Check recovery progress.");
        }
    }

    @Override
    public void presentResolved(ResolutionResult result) {
        model.append("Incident resolved. Fresh checks met the required recovery thresholds.");
    }

    @Override
    public void presentHistory(IncidentRecoveryRecord record) {
        if (record.getAttempts().isEmpty()) {
            model.append("No Docker recovery attempts recorded.");
        }
        record.getAttempts().forEach(attempt -> model.append(attempt.getCompletedAt().orElse(attempt.getStartedAt())
                + " — " + attempt.getMessage()));
        record.getVerificationStartedAt().ifPresent(start -> model.append("Verification started " + start));
    }

    @Override
    public void presentError(String message) {
        model.append(message);
    }

    @Override
    public void presentRequestComplete() {
        uiThread.execute(model::publish);
    }
}
