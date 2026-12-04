package interface_adapter.recover_service;

import use_case.recover_service.RecoveryInputBoundary;
import use_case.recover_service.RecoveryProposal;
import use_case.recover_service.RecoveryRequest;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** EDT entry point. Keeps each presenter response associated with the request that produced it. */
public final class RecoveryController {
    private final RecoveryInputBoundary recovery;
    private final RecoveryViewModel model;
    private final Executor uiThread;
    private CompletionStage<Void> active = CompletableFuture.completedFuture(null);
    private boolean accepting = true;
    private boolean busy;

    public RecoveryController(RecoveryInputBoundary recovery, RecoveryViewModel model, Executor uiThread) {
        this.recovery = recovery;
        this.model = model;
        this.uiThread = uiThread;
    }

    public void preview(UUID incidentId, UUID actionId) {
        submit(() -> recovery.previewRecovery(incidentId, actionId));
    }

    public void confirm(RecoveryProposal proposal) {
        submit(() -> recovery.executeRecovery(new RecoveryRequest(proposal)));
    }

    public void beginManualVerification(UUID incidentId) {
        submit(() -> recovery.beginManualVerification(incidentId));
    }

    public void verify(UUID incidentId) {
        submit(() -> recovery.verifyResolution(incidentId));
    }

    public void history(UUID incidentId) {
        submit(() -> recovery.loadHistory(incidentId));
    }

    /** Stops UI submissions and returns the work whose recording must finish before shutdown. */
    public CompletionStage<Void> stopAccepting() {
        accepting = false;
        return active;
    }

    private void submit(Supplier<CompletionStage<Void>> task) {
        if (!accepting || busy) {
            return;
        }
        busy = true;
        try {
            active = task.get();
        } catch (RuntimeException failure) {
            active = CompletableFuture.failedFuture(failure);
        }
        active.whenCompleteAsync((ignored, failure) -> {
            busy = false;
            if (accepting) {
                if (failure != null) {
                    model.append("Could not complete the recovery request. " + failure.getMessage());
                }
                model.publish();
            }
        }, uiThread);
    }
}
