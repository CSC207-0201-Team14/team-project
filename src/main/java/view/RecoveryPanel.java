package view;

import interface_adapter.investigate_incident.IncidentDetailsState;
import interface_adapter.investigate_incident.IncidentDetailsState.RecoveryChoice;
import interface_adapter.recover_service.RecoveryController;
import interface_adapter.recover_service.RecoveryViewModel;
import use_case.recover_service.RecoveryProposal;

import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.Objects;
import java.util.UUID;

/** Swing controls for the selected incident's recovery actions. */
final class RecoveryPanel extends JPanel {
    private final RecoveryController controller;
    private final Runnable refreshDetails;
    private final JComboBox<RecoveryChoice> recommendations = new JComboBox<>();
    private final JButton previewButton = SentinelStyle.secondaryButton("Preview");
    private final JButton confirmButton = SentinelStyle.secondaryButton("Confirm operation");
    private final JButton manualButton = SentinelStyle.secondaryButton("I applied a manual fix");
    private final JButton verifyButton = SentinelStyle.primaryButton("Check recovery progress");
    private final JButton historyButton = SentinelStyle.secondaryButton("Recovery history");
    private final JTextArea result = messageArea();
    private final JTextArea note = messageArea();

    private UUID incidentId;
    private long selection;
    private RecoveryProposal proposal;
    private long requestedSelection;
    private boolean refreshAfterRequest;
    private boolean unresolved;
    private boolean busy;
    private boolean updatingChoices;

    RecoveryPanel(RecoveryController controller, RecoveryViewModel model, Runnable refreshDetails) {
        this.controller = controller;
        this.refreshDetails = refreshDetails;
        model.addPropertyChangeListener(event -> {
            if (RecoveryViewModel.RESULT.equals(event.getPropertyName())) {
                showResult(model);
            }
        });
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        add(buildRecommendationArea());
        add(buildVerificationArea());
        result.setBorder(SentinelStyle.inset(8, 0));
        result.setAlignmentX(Component.LEFT_ALIGNMENT);
        result.getAccessibleContext().setAccessibleName("Recovery result");
        add(result);
        manualButton.setToolTipText("Start counting fresh checks from now for a fix you made outside Sentinel.");
        verifyButton.setToolTipText("Review monitoring results collected since the last recovery action or manual fix.");
        updateButtons();

        recommendations.addActionListener(event -> {
            if (!updatingChoices) {
                proposal = null;
                result.setText("");
                updateButtons();
            }
        });
        previewButton.addActionListener(event -> {
            RecoveryChoice choice = (RecoveryChoice) recommendations.getSelectedItem();
            start(() -> controller.preview(incidentId, choice.id()), false);
        });
        confirmButton.addActionListener(event -> confirm());
        manualButton.addActionListener(event -> start(
                () -> controller.beginManualVerification(incidentId), true));
        verifyButton.addActionListener(event -> start(() -> controller.verify(incidentId), true));
        historyButton.addActionListener(event -> start(() -> controller.history(incidentId), false));
    }

    private JPanel buildRecommendationArea() {
        recommendations.getAccessibleContext().setAccessibleName("Recommended recovery action");
        JPanel actions = SentinelStyle.surface(new GridLayout(1, 2, 8, 0));
        actions.add(previewButton);
        actions.add(confirmButton);

        JPanel area = SentinelStyle.surface(new BorderLayout(0, 6));
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        area.add(SentinelStyle.fieldGroup("Recommended action", recommendations), BorderLayout.NORTH);
        note.setForeground(SentinelStyle.MUTED);
        area.add(note, BorderLayout.CENTER);
        area.add(actions, BorderLayout.SOUTH);
        return area;
    }

    private JPanel buildVerificationArea() {
        JPanel area = SentinelStyle.surface(new GridLayout(0, 1, 0, 6));
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        area.setBorder(SentinelStyle.inset(10, 0));
        JLabel heading = new JLabel("Verify recovery");
        SentinelStyle.label(heading);
        area.add(heading);
        area.add(verifyButton);
        area.add(manualButton);
        area.add(historyButton);
        return area;
    }

    void select(UUID id) {
        if (Objects.equals(incidentId, id)) {
            return;
        }
        selection++;
        incidentId = id;
        unresolved = false;
        proposal = null;
        result.setText("");
        note.setText("");
        recommendations.removeAllItems();
        updateButtons();
    }

    void showDetails(IncidentDetailsState details) {
        select(details.getIncidentId());
        unresolved = !details.getStatus().equals("Resolved");
        note.setText(details.getRecommendationNote());
        RecoveryChoice selected = (RecoveryChoice) recommendations.getSelectedItem();
        updatingChoices = true;
        recommendations.removeAllItems();
        details.getRecoveryChoices().forEach(recommendations::addItem);
        if (selected != null) {
            details.getRecoveryChoices().stream().filter(choice -> choice.id().equals(selected.id())).findFirst()
                    .ifPresent(recommendations::setSelectedItem);
        }
        updatingChoices = false;
        if (proposal != null && !matchesCurrentChoice(proposal)) {
            proposal = null;
            result.setText("");
        }
        updateButtons();
    }

    private boolean matchesCurrentChoice(RecoveryProposal candidate) {
        RecoveryChoice current = (RecoveryChoice) recommendations.getSelectedItem();
        return unresolved && current != null && current.id().equals(candidate.getAction().getId());
    }

    private void confirm() {
        RecoveryProposal approved = proposal;
        if (approved == null) {
            return;
        }
        long currentSelection = selection;
        String target = approved.getContainerId() + " (" + approved.getState().getContainerIdentity().orElseThrow() + ")";
        int choice = JOptionPane.showConfirmDialog(this,
                approved.getDecision().getOperation().orElseThrow() + " " + target + "?",
                "Confirm Docker recovery", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.OK_OPTION && currentSelection == selection && proposal == approved && unresolved) {
            start(() -> controller.confirm(approved), true);
        }
    }

    private void start(Runnable operation, boolean refresh) {
        requestedSelection = selection;
        refreshAfterRequest = refresh;
        proposal = null;
        busy = true;
        result.setText("Working...");
        updateButtons();
        operation.run();
    }

    private void showResult(RecoveryViewModel state) {
        busy = false;
        if (selection == requestedSelection) {
            RecoveryProposal candidate = state.proposal();
            if (candidate == null || matchesCurrentChoice(candidate)) {
                proposal = candidate;
                result.setText(state.text());
            } else {
                proposal = null;
                result.setText("");
            }
            if (refreshAfterRequest) {
                refreshDetails.run();
            }
        }
        updateButtons();
    }

    private void updateButtons() {
        recommendations.setEnabled(!busy && unresolved && recommendations.getItemCount() > 0);
        previewButton.setEnabled(recommendations.isEnabled());
        confirmButton.setEnabled(!busy && unresolved && proposal != null);
        manualButton.setEnabled(!busy && unresolved);
        verifyButton.setEnabled(!busy && unresolved);
        historyButton.setEnabled(!busy && incidentId != null);
    }

    private static JTextArea messageArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setForeground(SentinelStyle.TEXT);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }
}
