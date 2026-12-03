package view;

import interface_adapter.investigate_incident.IncidentDetailsState;
import interface_adapter.investigate_incident.IncidentListItem;
import interface_adapter.investigate_incident.IncidentViewModel;
import interface_adapter.investigate_incident.InvestigateIncidentController;
import interface_adapter.recover_service.RecoveryViewModel;
import interface_adapter.recover_service.RecoveryController;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.DefaultCaret;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.beans.PropertyChangeEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Use Case 3 panel: pick a monitored system, choose one of its incidents, and read the presenter's
 * explanation of it. It only forwards selections to the controller and renders the view model.
 */
public final class IncidentView extends JPanel {
    private static final String NO_SYSTEMS = "Save a system in the Configure tab to see its incidents.";
    private static final String NO_SELECTION = "Select an incident to investigate it.";
    private static final String NO_INCIDENTS = "No incidents have been recorded for this system.";

    private final IncidentViewModel viewModel;
    private final JComboBox<SystemChoice> systems = new JComboBox<>();
    private final JButton refresh = SentinelStyle.secondaryButton("Refresh");
    private final JButton jumpToRecovery = SentinelStyle.secondaryButton("Go to recovery");
    private final DefaultListModel<IncidentListItem> incidentItems = new DefaultListModel<>();
    private final JList<IncidentListItem> incidentList = new JList<>(incidentItems);
    private final JLabel status = new JLabel(" ");

    private final JTextArea title = section();
    private final JTextArea statusText = section();
    private final JTextArea causeText = section();
    private final JTextArea failuresText = section();
    private final JTextArea evidenceText = section();
    private final JTextArea impactText = section();
    private final JTextArea nextStepsText = section();
    private final RecoveryPanel recovery;
    private final JPanel recoverySection;
    private final JTextArea historyText = section();
    private final JPanel details = new WidthTrackingPanel();
    private final JScrollPane detailsScroll = SentinelStyle.scroll(details);

    private InvestigateIncidentController controller;
    private UUID displayedIncidentId;
    private boolean updating;

    public IncidentView(IncidentViewModel viewModel, RecoveryController recoveryController, RecoveryViewModel recoveryModel) {
        super(new BorderLayout(8, 10));
        this.viewModel = Objects.requireNonNull(viewModel, "viewModel");
        setBackground(SentinelStyle.CANVAS);
        setBorder(SentinelStyle.inset(12, 12));

        JPanel toolbar = SentinelStyle.card(new BorderLayout(10, 0));
        toolbar.add(SentinelStyle.fieldGroup("Monitored system", systems), BorderLayout.CENTER);
        JPanel buttons = SentinelStyle.surface(new GridLayout(1, 0, 8, 0));
        buttons.add(refresh);
        buttons.add(jumpToRecovery);
        JPanel actions = SentinelStyle.surface(new BorderLayout());
        actions.add(buttons, BorderLayout.SOUTH);
        toolbar.add(actions, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        incidentList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        incidentList.setCellRenderer(new IncidentRowRenderer());
        incidentList.getAccessibleContext().setAccessibleName("Incidents, newest first");
        JPanel listSection = SentinelStyle.section("Incidents (newest first)", SentinelStyle.scroll(incidentList));
        listSection.setMinimumSize(new Dimension(230, 120));
        listSection.setPreferredSize(new Dimension(300, 300));

        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 2f));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        title.setText(NO_SELECTION);
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setBackground(SentinelStyle.CANVAS);
        details.setBorder(SentinelStyle.inset(0, 4));
        title.setBorder(SentinelStyle.inset(8, 8));
        details.add(title);
        addDetail("Status", statusText);
        addDetail("Suspected cause", causeText);
        addDetail("Recorded failures", failuresText);
        addDetail("Evidence", evidenceText);
        addDetail("Potential impact", impactText);
        addDetail("Next steps", nextStepsText);
        recovery = new RecoveryPanel(recoveryController, recoveryModel, this::refreshSelectedIncident);
        recoverySection = addDetail("Recovery", recovery);
        recoverySection.setFocusable(true);
        recoverySection.getAccessibleContext().setAccessibleName("Recovery");
        jumpToRecovery.addActionListener(event -> {
            detailsScroll.getVerticalScrollBar().setValue(recoverySection.getY());
            recoverySection.requestFocusInWindow();
        });
        addDetail("History", historyText);
        detailsScroll.getVerticalScrollBar().setUnitIncrement(16);
        detailsScroll.setMinimumSize(new Dimension(375, 120));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listSection, detailsScroll);
        split.setResizeWeight(0.30);
        split.setDividerSize(10);
        split.setBorder(null);
        split.setBackground(SentinelStyle.CANVAS);
        add(split, BorderLayout.CENTER);
        status.setBorder(SentinelStyle.inset(2, 4));
        status.setForeground(SentinelStyle.MUTED);
        add(status, BorderLayout.SOUTH);

        showNoDetails(NO_SYSTEMS);
        updateActions();
        viewModel.addPropertyChangeListener(this::modelChanged);
    }

    public void connect(InvestigateIncidentController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
        systems.addActionListener(event -> {
            if (!updating) {
                showNoDetails(NO_SELECTION);
                requestIncidents();
            }
        });
        refresh.addActionListener(event -> {
            requestIncidents();
            refreshSelectedIncident();
        });
        incidentList.addListSelectionListener(event -> {
            IncidentListItem selected = incidentList.getSelectedValue();
            if (!updating && !event.getValueIsAdjusting() && selected != null) {
                showNoDetails("Opening incident…");
                setStatus("Opening incident…");
                recovery.select(selected.getIncidentId());
                controller.openIncident(selected.getIncidentId());
            }
        });
    }

    /** Replaces the systems to choose from, in display order, keeping the current choice when it still exists. */
    public void showSystems(Map<UUID, String> namesById) {
        UUID previous = selectedSystem();
        updating = true;
        systems.removeAllItems();
        namesById.forEach((id, name) -> systems.addItem(new SystemChoice(id, name)));
        int index = indexOfSystem(previous);
        if (index >= 0) {
            systems.setSelectedIndex(index);
        }
        updating = false;
        updateActions();
        if (systems.getItemCount() == 0) {
            incidentItems.clear();
            showNoDetails(NO_SYSTEMS);
        } else if (index < 0) {
            requestIncidents();
        }
    }

    /** Adds or renames one system after it was saved in the Configure tab. */
    public void showSavedSystem(UUID systemId, String name) {
        Map<UUID, String> names = new LinkedHashMap<>();
        for (int i = 0; i < systems.getItemCount(); i++) {
            names.put(systems.getItemAt(i).id, systems.getItemAt(i).name);
        }
        names.put(systemId, name);
        showSystems(names);
        if (systemId.equals(selectedSystem())) {
            refreshSelectedIncident();
        }
    }

    private void modelChanged(PropertyChangeEvent event) {
        switch (event.getPropertyName()) {
            case IncidentViewModel.INCIDENTS:
                showIncidents(viewModel.getIncidents());
                break;
            case IncidentViewModel.DETAILS:
                viewModel.getDetails().ifPresent(this::showDetails);
                break;
            case IncidentViewModel.ERROR:
                status.setForeground(SentinelStyle.ERROR);
                status.setText(viewModel.getError());
                break;
            case IncidentViewModel.PROCESSED:
                if (event.getNewValue().equals(selectedSystem())) {
                    requestIncidents();
                    refreshSelectedIncident();
                }
                break;
            default:
                break;
        }
    }

    private void showIncidents(List<IncidentListItem> items) {
        UUID previous = incidentList.getSelectedValue() == null ? null
                : incidentList.getSelectedValue().getIncidentId();
        updating = true;
        incidentItems.clear();
        items.forEach(incidentItems::addElement);
        int index = -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getIncidentId().equals(previous)) {
                index = i;
            }
        }
        if (index >= 0) {
            incidentList.setSelectedIndex(index);
        }
        updating = false;
        if (index < 0) {
            showNoDetails(items.isEmpty() ? NO_INCIDENTS : NO_SELECTION);
        }
        setStatus(items.isEmpty() ? "No incidents" : items.size() + " incident" + (items.size() == 1 ? "" : "s"));
    }

    private void showDetails(IncidentDetailsState state) {
        IncidentListItem selected = incidentList.getSelectedValue();
        if (selected == null || !selected.getIncidentId().equals(state.getIncidentId())) {
            return; // A response for an incident that is no longer selected.
        }
        boolean changedIncident = !state.getIncidentId().equals(displayedIncidentId);
        displayedIncidentId = state.getIncidentId();
        title.setText(state.getTitle());
        statusText.setText(state.getStatus() + "\n" + state.getTimeline());
        causeText.setText(state.getSuspectedCause());
        failuresText.setText(state.getRecordedFailures());
        evidenceText.setText(state.getEvidence());
        impactText.setText(state.getPotentialImpact());
        nextStepsText.setText(state.getNextSteps());
        recovery.showDetails(state);
        historyText.setText(state.getHistory());
        setDetailsVisible(true);
        jumpToRecovery.setEnabled(true);
        if (changedIncident) {
            SwingUtilities.invokeLater(() -> {
                if (state.getIncidentId().equals(displayedIncidentId)) {
                    detailsScroll.getVerticalScrollBar().setValue(0);
                }
            });
        }
        setStatus("Showing incident details");
        // Opening an incident can move it from Open to Investigating, so refresh the row's status.
        if (!state.getStatus().equals(selected.getStatus())) {
            requestIncidents();
        }
    }

    private void showNoDetails(String message) {
        displayedIncidentId = null;
        jumpToRecovery.setEnabled(false);
        recovery.select(null);
        title.setText(message);
        setDetailsVisible(false);
    }

    private void setDetailsVisible(boolean visible) {
        for (Component component : details.getComponents()) {
            if (component != title) {
                component.setVisible(visible);
            }
        }
        details.revalidate();
        details.repaint();
    }

    private void requestIncidents() {
        UUID systemId = selectedSystem();
        if (controller == null || systemId == null) {
            return;
        }
        setStatus("Loading incidents…");
        controller.listIncidents(systemId);
    }

    private void setStatus(String message) {
        status.setForeground(SentinelStyle.MUTED);
        status.setText(message);
    }

    private void updateActions() {
        boolean hasSystems = systems.getItemCount() > 0;
        systems.setEnabled(hasSystems);
        refresh.setEnabled(hasSystems);
    }

    private void refreshSelectedIncident() {
        IncidentListItem selected = incidentList.getSelectedValue();
        if (controller != null && selected != null) {
            controller.openIncident(selected.getIncidentId());
        }
    }

    private UUID selectedSystem() {
        SystemChoice choice = (SystemChoice) systems.getSelectedItem();
        return choice == null ? null : choice.id;
    }

    private int indexOfSystem(UUID systemId) {
        for (int i = 0; i < systems.getItemCount(); i++) {
            if (systems.getItemAt(i).id.equals(systemId)) {
                return i;
            }
        }
        return -1;
    }

    private static JTextArea section() {
        JTextArea text = new JTextArea();
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setFont(UIManager.getFont("Label.font"));
        text.setForeground(SentinelStyle.TEXT);
        // Keep the caret from scrolling the details pane to the last section that was filled.
        ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        return text;
    }

    private JPanel addDetail(String heading, JComponent body) {
        JPanel card = SentinelStyle.section(heading, body);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        details.add(card);
        details.add(Box.createVerticalStrut(8));
        return card;
    }

    private static final class IncidentRowRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                       boolean selected, boolean focused) {
            super.getListCellRendererComponent(list, value, index, selected, focused);
            if (!focused) {
                setBorder(SentinelStyle.inset(8, 8));
            }
            setBackground(selected ? SentinelStyle.SELECTED : SentinelStyle.SURFACE);
            setForeground(SentinelStyle.TEXT);
            return this;
        }
    }

    private static final class SystemChoice {
        private final UUID id;
        private final String name;

        private SystemChoice(UUID id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public String toString() {
            return name + " (" + id.toString().substring(0, 8) + ")";
        }
    }

    /** Lets wrapped text follow the scroll pane's width instead of growing sideways. */
    private static final class WidthTrackingPanel extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 16;
        }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
