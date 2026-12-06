package view;

import entity.RecoveryAction;
import entity.ServiceHealth;
import interface_adapter.investigate_incident.IncidentDetailsState;
import interface_adapter.investigate_incident.IncidentDetailsState.RecoveryChoice;
import interface_adapter.recover_service.RecoveryController;
import interface_adapter.recover_service.RecoveryViewModel;
import interface_adapter.recover_service.RecoveryPresenter;
import use_case.recover_service.ContainerState;
import use_case.recover_service.RecoveryDecision;
import use_case.recover_service.RecoveryOperation;
import use_case.recover_service.RecoveryProposal;
import use_case.recover_service.ServiceVerification;
import use_case.recover_service.RecoveryInputBoundary;
import use_case.recover_service.RecoveryRequest;
import use_case.recover_service.VerificationResult;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.beans.PropertyChangeListener;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class RecoveryUiChecks {
    public static void main(String[] args) throws Exception {
        RecoveryViewModel recoveryModel = new RecoveryViewModel();
        RecoveryPresenter presenter = new RecoveryPresenter(recoveryModel);
        PendingRecovery pending = new PendingRecovery();
        RecoveryController controller = new RecoveryController(pending, SwingUtilities::invokeLater);
        AtomicReference<RecoveryPanel> panel = new AtomicReference<>();
        AtomicBoolean deliveredOnEdt = new AtomicBoolean();
        UUID incidentId = UUID.randomUUID();
        UUID actionId = UUID.randomUUID();
        SwingUtilities.invokeAndWait(() -> {
            RecoveryPanel recovery = new RecoveryPanel(controller, recoveryModel, () -> { });
            panel.set(recovery);
            recovery.showDetails(details(incidentId, List.of(new RecoveryChoice(actionId, "Recover DB"))));
            button(recovery, "Preview").doClick();
            require(actionId.equals(pending.action), "The selected recommendation ID crosses the boundary");
            recovery.showDetails(details(UUID.randomUUID(), List.of()));
            require(!button(recovery, "Preview").isEnabled(), "No recommendation means no action to preview");
        });

        UUID serviceId = UUID.randomUUID();
        RecoveryProposal proposal = new RecoveryProposal(new RecoveryAction(actionId, incidentId, serviceId,
                RecoveryAction.ActionType.RECOVER_DOCKER_CONTAINER, "Recover DB"), "DB", "db",
                new ContainerState(ContainerState.Status.EXITED, false, "canonical-id"),
                new ServiceVerification(serviceId, "DB", ServiceHealth.unobserved(serviceId), 0, 2, "Awaiting checks"),
                RecoveryDecision.perform(RecoveryOperation.START, "Container has stopped"), List.of());
        presenter.presentPreview(proposal);
        presenter.presentRequestComplete();
        pending.work.complete(null);
        SwingUtilities.invokeAndWait(() -> {
            RecoveryPanel recovery = panel.get();
            require(recoveryModel.text().contains("Click Confirm operation to start the container."),
                    "The confirmation prompt names the operation in readable words, not as an enum constant");
            require(!button(recovery, "Confirm operation").isEnabled(),
                    "A late preview cannot enable confirmation for a different selection");
            require(button(recovery, "I applied a manual fix").isEnabled(),
                    "Manual verification stays available without a Docker recommendation");

            pending.work = new CompletableFuture<>();
            recovery.showDetails(details(incidentId, List.of(new RecoveryChoice(actionId, "Recover DB"))));
            button(recovery, "Preview").doClick();
            recovery.showDetails(details(incidentId, List.of(new RecoveryChoice(UUID.randomUUID(), "Recover API"))));
        });
        presenter.presentPreview(proposal);
        presenter.presentRequestComplete();
        pending.work.complete(null);
        SwingUtilities.invokeAndWait(() -> {
            require(!button(panel.get(), "Confirm operation").isEnabled(),
                    "A late preview cannot authorize a replaced recommendation on the same incident");
            pending.work = new CompletableFuture<>();
            recoveryModel.addPropertyChangeListener(event -> deliveredOnEdt.set(
                    RecoveryViewModel.RESULT.equals(event.getPropertyName()) && SwingUtilities.isEventDispatchThread()));
            controller.history(incidentId);
        });
        presenter.presentVerification(new VerificationResult(incidentId,
                Instant.EPOCH, VerificationResult.Status.PENDING,
                List.of(new ServiceVerification(serviceId, "Database", ServiceHealth.unobserved(serviceId),
                        0, 2, "Awaiting checks"))));
        presenter.presentRequestComplete();
        pending.work.complete(null);
        SwingUtilities.invokeAndWait(() -> {
            require(deliveredOnEdt.get(), "The view model publishes on the EDT");
            require(recoveryModel.text().contains("click Check recovery progress"),
                    "Pending verification points to the progress button");
            require(recoveryModel.text().contains("Service Database") && recoveryModel.proposal() == null,
                    "Verification names the service and clears the previous preview");
        });
        publishesOneBatchPerRequestIncludingErrors(controller, presenter, pending, recoveryModel, incidentId, serviceId);
        discardsResponsesAfterClose(controller, presenter, pending, recoveryModel, incidentId);
        SwingUtilities.invokeAndWait(() -> keepsResolvedIncidentsReadOnly(panel.get()));
        System.out.println("UC4 Swing adapter checks passed");
    }

    /** Shutdown waits for accepted work, and a response that arrives after the UI closes is discarded. */
    private static void discardsResponsesAfterClose(RecoveryController controller, RecoveryPresenter presenter,
            PendingRecovery pending, RecoveryViewModel recoveryModel, UUID incidentId) throws Exception {
        AtomicReference<CompletionStage<Void>> drained = new AtomicReference<>();
        AtomicBoolean deliveredAfterClose = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            pending.work = new CompletableFuture<>();
            recoveryModel.addPropertyChangeListener(event -> deliveredAfterClose.set(true));
            controller.history(incidentId);
            drained.set(controller.stopAccepting());
            recoveryModel.close();
            require(!drained.get().toCompletableFuture().isDone(), "Shutdown waits for accepted work");
        });
        presenter.presentRequestComplete();
        pending.work.complete(null);
        drained.get().toCompletableFuture().join();
        SwingUtilities.invokeAndWait(() -> require(!deliveredAfterClose.get(), "Closed UI discards the response"));
    }

    /** Several outputs and an error from one request reach the view as one change, and the next request is admitted. */
    private static void publishesOneBatchPerRequestIncludingErrors(RecoveryController controller,
            RecoveryPresenter presenter, PendingRecovery pending, RecoveryViewModel recoveryModel,
            UUID incidentId, UUID serviceId) throws Exception {
        AtomicInteger results = new AtomicInteger();
        AtomicInteger requests = new AtomicInteger();
        PropertyChangeListener counter = event -> {
            if (RecoveryViewModel.RESULT.equals(event.getPropertyName())) {
                results.incrementAndGet();
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            recoveryModel.addPropertyChangeListener(counter);
            pending.work = new CompletableFuture<>();
            pending.requests = requests;
            controller.verify(incidentId);
            controller.verify(incidentId);
            require(requests.get() == 1, "A second request waits until the current one is published");
        });
        presenter.presentVerification(new VerificationResult(incidentId, Instant.EPOCH,
                VerificationResult.Status.PENDING, List.of(new ServiceVerification(serviceId, "Database",
                        ServiceHealth.unobserved(serviceId), 1, 2, "One passing check"))));
        presenter.presentError("Recovery records could not be read.");
        SwingUtilities.invokeAndWait(() -> require(results.get() == 0,
                "Nothing reaches the view before the request completes"));
        presenter.presentRequestComplete();
        pending.work.complete(null);
        SwingUtilities.invokeAndWait(() -> {
            require(results.get() == 1, "One request publishes exactly one change");
            require(recoveryModel.text().contains("1/2 passing checks")
                            && recoveryModel.text().endsWith("Recovery records could not be read."),
                    "The batch holds every line of the request, including the error from presentError");
            pending.work = new CompletableFuture<>();
            controller.history(incidentId);
            require(requests.get() == 2, "The next request is admitted once the previous one is published");
        });
        presenter.presentRequestComplete();
        pending.work.complete(null);
        SwingUtilities.invokeAndWait(() -> {
            require(results.get() == 2, "Each request publishes once");
            recoveryModel.removePropertyChangeListener(counter);
            pending.requests = null;
        });
    }

    private static void keepsResolvedIncidentsReadOnly(RecoveryPanel panel) {
        panel.showDetails(IncidentDetailsState.builder(UUID.randomUUID())
                .status("Resolved")
                .recoveryChoices(List.of(new RecoveryChoice(UUID.randomUUID(), "Recover DB")))
                .build());
        for (String label : List.of("Preview", "Confirm operation", "I applied a manual fix", "Check recovery progress")) {
            require(!button(panel, label).isEnabled(), label + " is disabled for a resolved incident");
        }
        require(button(panel, "Recovery history").isEnabled(), "Resolved incident history remains accessible");
        panel.select(null);
        require(!button(panel, "Recovery history").isEnabled(), "No selection has no recovery history");
    }

    private static IncidentDetailsState details(UUID id, List<RecoveryChoice> choices) {
        return IncidentDetailsState.builder(id).status("Investigating").recoveryChoices(choices).build();
    }

    private static JButton button(Container container, String label) {
        for (Component child : container.getComponents()) {
            if (child instanceof JButton && ((JButton) child).getText().equals(label)) {
                return (JButton) child;
            }
            if (child instanceof Container) {
                JButton nested = button((Container) child, label);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class PendingRecovery implements RecoveryInputBoundary {
        private CompletableFuture<Void> work = new CompletableFuture<>();
        private UUID action;
        private AtomicInteger requests;

        @Override
        public CompletionStage<Void> previewRecovery(UUID incidentId, UUID actionId) {
            action = actionId;
            return accept();
        }

        @Override
        public CompletionStage<Void> executeRecovery(RecoveryRequest request) { return accept(); }

        @Override
        public CompletionStage<Void> beginManualVerification(UUID incidentId) { return accept(); }

        @Override
        public CompletionStage<Void> verifyResolution(UUID incidentId) { return accept(); }

        @Override
        public CompletionStage<Void> loadHistory(UUID incidentId) { return accept(); }

        private CompletionStage<Void> accept() {
            if (requests != null) {
                requests.incrementAndGet();
            }
            return work;
        }
    }
}
