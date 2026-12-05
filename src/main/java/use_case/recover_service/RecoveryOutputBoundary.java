package use_case.recover_service;

import entity.IncidentRecoveryRecord;

/** Presenters marshal Swing updates onto the EDT. */
public interface RecoveryOutputBoundary {
    void presentPreview(RecoveryProposal preview);

    void presentAttempt(RecoveryAttemptResult result);

    void presentManualSteps(ManualRecoveryGuidance guidance);

    /** Verification is incomplete or could not be performed; the incident remains unresolved. */
    void presentVerification(VerificationResult result);

    void presentResolved(ResolutionResult result);

    void presentHistory(IncidentRecoveryRecord record);

    void presentError(String message);

    /**
     * Called exactly once after all output for one input-boundary call, including after errors.
     * Presenters may batch the preceding output and deliver it to the view here.
     */
    void presentRequestComplete();
}
