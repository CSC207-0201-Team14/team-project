package interface_adapter.recover_service;

import use_case.recover_service.RecoveryInputBoundary;
import use_case.recover_service.RecoveryProposal;
import use_case.recover_service.RecoveryRequest;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * EDT entry point. Admits one request at a time so each presenter batch belongs to the request that produced it.
 * Output, including errors, reaches the view only through the output boundary.
 */
public final class RecoveryController {
    private final RecoveryInputBoundary recovery;
    private final Executor uiThread;
    private CompletionStage<Void> active = CompletableFuture.completedFuture(null);
    private boolean accepting = true;
    private boolean busy;

    public RecoveryController(RecoveryInputBoundary recovery, Executor uiThread) {
        this.recovery = recovery;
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
            // The input boundary reports its own failures; this only keeps the controller usable.
            active = CompletableFuture.failedFuture(failure);
        }
        // The presenter queues its publish on the EDT before the request completes, so this runs after it.
        active.whenCompleteAsync((ignored, failure) -> busy = false, uiThread);
    }
}
