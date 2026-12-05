package view.monitor_service_health;

import entity.HealthCheckResult;
import entity.MonitoredSystem;
import entity.Service;
import interface_adapter.monitor_service_health.MonitoringController;
import interface_adapter.monitor_service_health.MonitoringViewModel;
import interface_adapter.monitor_service_health.MonitoringViewModel.HistoryFilter;
import view.SentinelStyle;

import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.HierarchyEvent;
import java.beans.PropertyChangeEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Saved configurations arrive from the configuration presenter; this view performs no file I/O. */
public final class MonitoringView extends JPanel {
    private static final long serialVersionUID = 1L;
    private final MonitoringController controller;
    private final MonitoringViewModel viewModel;
    private final JComboBox<MonitoredSystem> systemPicker = new JComboBox<>();
    private final JComboBox<Service> servicePicker = new JComboBox<>();
    private final JButton checkButton = SentinelStyle.secondaryButton("Check once");
    private final JButton startButton = SentinelStyle.primaryButton("Start");
    private final JButton startAllButton = SentinelStyle.secondaryButton("Start all");
    private final JButton stopButton = SentinelStyle.secondaryButton("Stop");
    private final JButton stopAllButton = SentinelStyle.secondaryButton("Stop all");
    private final JLabel statusLabel = new JLabel("No service selected");
    private final JLabel healthLabel = new JLabel("Health: UNKNOWN");
    private final JLabel targetLabel = new JLabel("Save a system in Configure to begin.");
    private final JLabel noticeLabel = new JLabel(" ");
    private final JTextArea startFailureDetails = new JTextArea();
    private final JLabel errorLabel = new JLabel(" ");
    private final JLabel historySummary = new JLabel(" ");
    private final JComboBox<HistoryFilter> historyFilter = new JComboBox<>(HistoryFilter.values());
    private List<MonitoredSystem> systems = List.of();
    private boolean updatingPickers;

    private final DefaultTableModel tableModel = new DefaultTableModel(
            new String[]{"Time (UTC)", "Result", "Response (ms)", "Message"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private final JTable historyTable = new JTable(tableModel);

    public MonitoringView(MonitoringController controller, MonitoringViewModel viewModel) {
        this.controller = Objects.requireNonNull(controller, "controller");
        this.viewModel = Objects.requireNonNull(viewModel, "viewModel");
        setLayout(new BorderLayout(0, 10));
        setBackground(SentinelStyle.CANVAS);
        setBorder(SentinelStyle.inset(12, 12));
        systemPicker.setName("monitorSystem");
        servicePicker.setName("monitorService");
        systemPicker.setRenderer(new ChoiceRenderer());
        servicePicker.setRenderer(new ChoiceRenderer());
        add(buildToolbar(), BorderLayout.NORTH);
        add(buildHistory(), BorderLayout.CENTER);

        systemPicker.addActionListener(event -> {
            if (!updatingPickers) {
                populateServices(null);
            }
        });
        servicePicker.addActionListener(event -> {
            if (!updatingPickers) {
                selectService();
            }
        });
        checkButton.addActionListener(event -> {
            Service selected = selectedService();
            if (selected != null) {
                controller.checkOnce(selected);
            }
        });
        startButton.addActionListener(event -> {
            Service selected = selectedService();
            if (selected != null) {
                controller.startMonitoring(selected);
                refresh();
            }
        });
        startAllButton.setToolTipText("Start monitoring every saved service in the selected system.");
        startAllButton.addActionListener(event -> {
            MonitoredSystem system = selectedSystem();
            if (system != null) {
                controller.startAll(system.getServices());
                refresh();
            }
        });
        stopButton.addActionListener(event -> {
            Service selected = selectedService();
            if (selected != null) {
                controller.stopMonitoring(selected.getId());
                refresh();
            }
        });
        stopAllButton.setToolTipText("Stop monitoring services in every system.");
        stopAllButton.addActionListener(event -> {
            controller.stopAll();
            refresh();
        });
        historyFilter.setSelectedItem(viewModel.getHistoryFilter());
        historyFilter.addActionListener(event -> viewModel.setHistoryFilter(
                (HistoryFilter) historyFilter.getSelectedItem()));
        viewModel.addPropertyChangeListener(this::modelChanged);
        refresh();
        refreshHistory();
    }

    private JPanel buildToolbar() {
        JPanel choices = SentinelStyle.surface(new GridLayout(1, 2, 12, 0));
        choices.add(SentinelStyle.fieldGroup("System", systemPicker));
        choices.add(SentinelStyle.fieldGroup("Service", servicePicker));

        JPanel actions = SentinelStyle.surface(new FlowLayout(FlowLayout.LEADING, 6, 0));
        actions.add(checkButton);
        actions.add(startButton);
        actions.add(startAllButton);
        actions.add(stopButton);
        actions.add(stopAllButton);

        JPanel badges = SentinelStyle.surface(new FlowLayout(FlowLayout.TRAILING, 12, 0));
        statusLabel.setForeground(SentinelStyle.MUTED);
        healthLabel.setFont(healthLabel.getFont().deriveFont(Font.BOLD));
        badges.add(statusLabel);
        badges.add(healthLabel);

        JPanel controls = SentinelStyle.surface(new BorderLayout(8, 0));
        controls.add(actions, BorderLayout.WEST);
        controls.add(badges, BorderLayout.CENTER);

        JPanel messages = SentinelStyle.surface(new BorderLayout());
        messages.setLayout(new BoxLayout(messages, BoxLayout.Y_AXIS));
        targetLabel.setForeground(SentinelStyle.MUTED);
        errorLabel.setForeground(SentinelStyle.ERROR);
        messages.add(targetLabel);
        messages.add(noticeLabel);
        startFailureDetails.setEditable(false);
        startFailureDetails.setOpaque(false);
        startFailureDetails.setLineWrap(true);
        startFailureDetails.setWrapStyleWord(true);
        startFailureDetails.setFont(noticeLabel.getFont());
        startFailureDetails.setForeground(SentinelStyle.WARNING);
        startFailureDetails.setVisible(false);
        startFailureDetails.getAccessibleContext().setAccessibleName("Monitoring start failures");
        messages.add(startFailureDetails);
        messages.add(errorLabel);

        JPanel toolbar = SentinelStyle.card(new BorderLayout(0, 10));
        toolbar.add(choices, BorderLayout.NORTH);
        toolbar.add(controls, BorderLayout.CENTER);
        toolbar.add(messages, BorderLayout.SOUTH);
        // BorderLayout gives the toolbar its preferred height even at the window minimum.
        toolbar.setMinimumSize(new Dimension(toolbar.getMinimumSize().width, toolbar.getPreferredSize().height));
        return toolbar;
    }

    private JPanel buildHistory() {
        JTable table = historyTable;
        table.getAccessibleContext().setAccessibleName("Check history");
        table.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && table.isShowing()) {
                SwingUtilities.invokeLater(this::scrollToNewestCheck);
            }
        });
        table.setFillsViewportHeight(true);
        table.setRowHeight(Math.max(26, table.getFontMetrics(table.getFont()).getHeight() + 8));
        table.setShowVerticalLines(false);
        table.setGridColor(SentinelStyle.BORDER);
        table.setSelectionBackground(SentinelStyle.SELECTED);
        table.setSelectionForeground(SentinelStyle.TEXT);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(180);
        table.getColumnModel().getColumn(1).setPreferredWidth(115);
        table.getColumnModel().getColumn(3).setPreferredWidth(320);
        table.setDefaultRenderer(Object.class, new HistoryCellRenderer());
        JPanel results = SentinelStyle.surface(new BorderLayout(0, 8));
        historyFilter.setName("monitorHistoryFilter");
        JPanel filters = SentinelStyle.surface(new FlowLayout(FlowLayout.LEADING, 0, 0));
        filters.add(SentinelStyle.fieldGroup("Filter results", historyFilter));
        results.add(filters, BorderLayout.NORTH);
        JScrollPane scroll = SentinelStyle.scroll(table);
        int minimumTableHeight = table.getTableHeader().getPreferredSize().height + 3 * table.getRowHeight();
        scroll.setMinimumSize(new Dimension(scroll.getMinimumSize().width, minimumTableHeight));
        results.add(scroll, BorderLayout.CENTER);
        historySummary.setForeground(SentinelStyle.MUTED);
        results.add(historySummary, BorderLayout.SOUTH);
        return SentinelStyle.section("Check history", results);
    }

    /** Updates the complete saved roster on the EDT, preserving the selection by ID. */
    public void showSystems(List<MonitoredSystem> configured) {
        MonitoredSystem previousSystem = selectedSystem();
        Service previousService = selectedService();
        UUID systemId = previousSystem == null ? null : previousSystem.getId();
        UUID serviceId = previousService == null ? null : previousService.getId();
        systems = List.copyOf(configured);
        int stopped = controller.reconcileServices(systems.stream()
                .flatMap(system -> system.getServices().stream()).collect(Collectors.toList()));
        if (stopped > 0) {
            showNotice("Configuration changed. Stopped " + stopped + (stopped == 1 ? " session." : " sessions.")
                    + " Use Start or Start all to resume.", SentinelStyle.WARNING);
        }
        updatingPickers = true;
        try {
            systemPicker.removeAllItems();
            for (MonitoredSystem system : systems) {
                systemPicker.addItem(system);
            }
            for (MonitoredSystem system : systems) {
                if (system.getId().equals(systemId)) {
                    systemPicker.setSelectedItem(system);
                    break;
                }
            }
        } finally {
            updatingPickers = false;
        }
        populateServices(serviceId);
    }

    /** A successful save updates just that system; other saved systems remain available. */
    public void showSavedSystem(MonitoredSystem saved) {
        Objects.requireNonNull(saved, "saved");
        List<MonitoredSystem> updated = new ArrayList<>(systems);
        updated.removeIf(system -> system.getId().equals(saved.getId()));
        updated.add(saved);
        showSystems(updated);
    }

    private void populateServices(UUID preferredId) {
        updatingPickers = true;
        try {
            servicePicker.removeAllItems();
            MonitoredSystem system = selectedSystem();
            if (system != null) {
                for (Service service : system.getServices()) {
                    servicePicker.addItem(service);
                }
                for (Service service : system.getServices()) {
                    if (service.getId().equals(preferredId)) {
                        servicePicker.setSelectedItem(service);
                        break;
                    }
                }
            }
        } finally {
            updatingPickers = false;
        }
        selectService();
    }

    private void showNotice(String text, Color color) {
        startFailureDetails.setText("");
        startFailureDetails.setVisible(false);
        noticeLabel.setForeground(color);
        noticeLabel.setText(text);
    }

    private MonitoredSystem selectedSystem() {
        return (MonitoredSystem) systemPicker.getSelectedItem();
    }

    private Service selectedService() {
        return (Service) servicePicker.getSelectedItem();
    }

    private void selectService() {
        Service selected = selectedService();
        viewModel.selectService(selected == null ? null : selected.getId());
    }

    private void modelChanged(PropertyChangeEvent event) {
        switch (event.getPropertyName()) {
            case MonitoringViewModel.START_RESULT:
                showNotice(viewModel.getStartSummary(), viewModel.getStartFailures().isEmpty()
                        ? SentinelStyle.MUTED : SentinelStyle.WARNING);
                startFailureDetails.setText(String.join("\n", viewModel.getStartFailures()));
                startFailureDetails.setVisible(!viewModel.getStartFailures().isEmpty());
                refresh();
                revalidate();
                repaint();
                break;
            case MonitoringViewModel.RESULT:
                HealthCheckResult result = (HealthCheckResult) event.getNewValue();
                Service service = selectedService();
                if (service != null && service.getId().equals(result.getServiceId())) {
                    refreshHistory();
                }
                break;
            case MonitoringViewModel.FILTER:
                historyFilter.setSelectedItem(viewModel.getHistoryFilter());
                refreshHistory();
                break;
            case MonitoringViewModel.SELECTION:
                refresh();
                refreshHistory();
                break;
            case MonitoringViewModel.HEALTH:
            case MonitoringViewModel.ERROR:
                refresh();
                break;
            default:
                break;
        }
    }

    private void refresh() {
        Service service = selectedService();
        boolean running = service != null && controller.isMonitoring(service.getId());
        checkButton.setEnabled(service != null && !running);
        startButton.setEnabled(service != null && !running);
        MonitoredSystem currentSystem = selectedSystem();
        startAllButton.setEnabled(currentSystem != null && currentSystem.getServices().stream()
                .anyMatch(candidate -> !controller.isMonitoring(candidate.getId())));
        stopButton.setEnabled(running);
        stopAllButton.setEnabled(systems.stream().flatMap(system -> system.getServices().stream())
                .anyMatch(candidate -> controller.isMonitoring(candidate.getId())));
        statusLabel.setText(service == null ? "No service selected" : running ? "Monitoring" : "Stopped");
        healthLabel.setText("Health: " + viewModel.getHealthStatus());
        switch (viewModel.getHealthStatus()) {
            case HEALTHY:
                healthLabel.setForeground(SentinelStyle.SUCCESS);
                break;
            case UNHEALTHY:
                healthLabel.setForeground(SentinelStyle.ERROR);
                break;
            default:
                healthLabel.setForeground(SentinelStyle.MUTED);
        }
        targetLabel.setText(service == null ? "Save a system and service in Configure to begin."
                : service.getMonitoringTarget().getMethod() + " "
                + service.getMonitoringTarget().getEndpoint().map(Object::toString)
                        .orElseGet(() -> service.getMonitoringTarget().getContainerId().orElse("")));
        targetLabel.setToolTipText(service == null ? null : targetLabel.getText());
        historyFilter.setEnabled(service != null);
        String error = viewModel.getErrorMessage();
        // Keep a line for errors so displaying one does not shrink the history viewport.
        errorLabel.setText(error.isEmpty() ? " " : "Error: " + error);
        errorLabel.setToolTipText(error.isEmpty() ? null : errorLabel.getText());
    }

    private void refreshHistory() {
        List<HealthCheckResult> results = viewModel.getFilteredResults();
        tableModel.setRowCount(0);
        for (HealthCheckResult result : results) {
            tableModel.addRow(new Object[]{result.getTimestamp().toString(), result.getOutcome(),
                    result.getResponseTimeMs().isPresent() ? result.getResponseTimeMs().getAsLong() : "",
                    result.getMessage()});
        }
        int count = tableModel.getRowCount();
        int total = viewModel.getResultCount();
        if (total == 0) {
            historySummary.setText("No checks recorded for this service.");
        } else if (count == 0) {
            historySummary.setText("No matching checks among " + total + " recorded.");
        } else if (viewModel.getHistoryFilter() == HistoryFilter.ALL) {
            historySummary.setText(count + (count == 1 ? " check recorded" : " checks recorded"));
        } else {
            historySummary.setText("Showing " + count + " of " + total + " checks");
        }
        SwingUtilities.invokeLater(this::scrollToNewestCheck);
    }

    private void scrollToNewestCheck() {
        int lastRow = historyTable.getRowCount() - 1;
        if (lastRow >= 0) {
            historyTable.scrollRectToVisible(historyTable.getCellRect(lastRow, 0, true));
        }
    }

    private static final class HistoryCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                        boolean focused, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            if (!selected) {
                setBackground(row % 2 == 0 ? SentinelStyle.SURFACE : SentinelStyle.CANVAS);
                setForeground(outcomeColor(value));
            }
            setToolTipText(value == null || value.toString().isBlank() ? null : value.toString());
            return this;
        }

        private static Color outcomeColor(Object value) {
            if (value == HealthCheckResult.Outcome.PASS) {
                return SentinelStyle.SUCCESS;
            }
            if (value == HealthCheckResult.Outcome.FAIL) {
                return SentinelStyle.ERROR;
            }
            if (value == HealthCheckResult.Outcome.MONITORING_ERROR) {
                return SentinelStyle.WARNING;
            }
            return SentinelStyle.TEXT;
        }
    }

    private static final class ChoiceRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                       boolean selected, boolean focused) {
            super.getListCellRendererComponent(list, value, index, selected, focused);
            if (value instanceof MonitoredSystem) {
                setText(((MonitoredSystem) value).getName());
            } else if (value instanceof Service) {
                Service service = (Service) value;
                setText(service.getName() + " (" + service.getMonitoringTarget().getMethod() + ")");
            }
            return this;
        }
    }
}
