package interface_adapter.recover_service;

import entity.IncidentRecoveryRecord;
import use_case.recover_service.ManualRecoveryGuidance;
import use_case.recover_service.RecoveryAttemptResult;
import use_case.recover_service.RecoveryOutputBoundary;
import use_case.recover_service.RecoveryPreview;
import use_case.recover_service.ResolutionResult;
import use_case.recover_service.VerificationResult;

/** Formats recovery output for the shared view model. */
public final class RecoveryPresenter implements RecoveryOutputBoundary {
    private final RecoveryViewModel model;

    public RecoveryPresenter(RecoveryViewModel model) {
        this.model = model;
    }

    @Override
    public void presentPreview(RecoveryPreview current) {
        model.append(current.getServiceName() + " (" + current.getContainerId() + "): " + current.getState());
        model.append(current.getTargetHealth().getExplanation());
        model.append(current.getDecision().getExplanation());
        current.getManualSteps().forEach(model::append);
        if (current.getDecision().isSupported()) {
            model.setPendingPreview(current);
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
    }

    @Override
    public void presentVerification(VerificationResult result) {
        model.append("Verifying since " + result.getVerificationStartedAt());
        result.getRemainingServices().forEach(service -> model.append("Service " + service.getServiceName()
                + " — " + service.getConsecutivePasses() + "/" + service.getRequiredPasses()
                + " passing checks. " + service.getExplanation()));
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
        record.getAttempts().forEach(attempt -> model.append(attempt.getCompletedAt() + " — " + attempt.getMessage()));
        record.getVerificationStartedAt().ifPresent(start -> model.append("Verification started " + start));
    }

    @Override
    public void presentError(String message) {
        model.append(message);
    }
}
