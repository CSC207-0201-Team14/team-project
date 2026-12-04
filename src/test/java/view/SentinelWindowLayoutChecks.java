package view;

import entity.Dependency;
import entity.HealthCheckResult;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import interface_adapter.configure_monitored_system.ConfigurationPresenter;
import interface_adapter.configure_monitored_system.ConfigurationViewModel;
import interface_adapter.investigate_incident.IncidentViewModel;
import interface_adapter.monitor_service_health.MonitoringController;
import interface_adapter.monitor_service_health.MonitoringPresenter;
import interface_adapter.monitor_service_health.MonitoringViewModel;
import interface_adapter.recover_service.RecoveryController;
import interface_adapter.recover_service.RecoveryViewModel;
import use_case.monitor_service_health.MonitoringSessionInteractor;
import view.monitor_service_health.MonitoringView;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Point;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static support.Checks.check;
import static support.TestData.at;
import static support.TestData.observation;
import static support.TestData.service;

/** Swing layout regression checks for a real display or Xvfb. */
public final class SentinelWindowLayoutChecks {
    public static void main(String[] args) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("Sentinel window layout checks require a display");
            return;
        }

        var fixture = new Fixture();
        try {
            SwingUtilities.invokeAndWait(() -> {
                if (args.length > 0) {
                    float fontScale = Float.parseFloat(args[0]);
                    var defaults = UIManager.getLookAndFeelDefaults();
                    for (Object key : List.copyOf(defaults.keySet())) {
                        if (defaults.get(key) instanceof FontUIResource) {
                            var font = defaults.getFont(key);
                            defaults.put(key, new FontUIResource(font.deriveFont(font.getSize2D() * fontScale)));
                        }
                    }
                }
                fixture.open();
            });
            SwingUtilities.invokeAndWait(fixture::checkMinimumAndShowMonitor);
            SwingUtilities.invokeAndWait(fixture::checkNewestAndAppendAnother);
            SwingUtilities.invokeAndWait(fixture::checkNewestIsVisible);
        } finally {
            if (fixture.window != null) {
                SwingUtilities.invokeAndWait(fixture.window::dispose);
            }
        }
        System.out.println("Sentinel window layout checks passed");
    }

    private static final class Fixture {
        private final UUID apiId = UUID.randomUUID();
        private final MonitoringViewModel monitorModel = new MonitoringViewModel();
        private SentinelWindow window;
        private ConfigurationView configure;
        private JTabbedPane tabs;
        private JTable history;

        void open() {
            UUID systemId = UUID.randomUUID();
            UUID databaseId = UUID.randomUUID();
            var api = service(apiId, systemId, "Orders API",
                    MonitoringTarget.http(URI.create("http://localhost:8080/health")));
            var database = service(databaseId, systemId, "Inventory",
                    MonitoringTarget.docker("inventory"));
            var system = new MonitoredSystem(systemId, "Store demo", "A saved test system.",
                    List.of(api, database), List.of(new Dependency(UUID.randomUUID(), apiId, databaseId)));

            var configModel = new ConfigurationViewModel();
            configure = new ConfigurationView(configModel);
            new ConfigurationPresenter(configModel, Runnable::run).presentSaved(system);
            var monitorPresenter = new MonitoringPresenter(monitorModel, Runnable::run);
            var sessions = new MonitoringSessionInteractor(unused -> { }, (task, interval) -> () -> { },
                    monitorPresenter);
            var monitor = new MonitoringView(new MonitoringController(unused -> { }, sessions, monitorPresenter),
                    monitorModel);
            monitor.showSystems(List.of(system));
            history = children(monitor, JTable.class).get(0);
            var recoveryModel = new RecoveryViewModel();
            var incidents = new IncidentView(new IncidentViewModel(),
                    new RecoveryController(null, recoveryModel, SwingUtilities::invokeLater), recoveryModel);

            window = new SentinelWindow(configure, monitor, incidents, () -> true, () -> { });
            window.setVisible(true);
            tabs = (JTabbedPane) window.getContentPane();
        }

        void checkMinimumAndShowMonitor() {
            window.setSize(window.getMinimumSize());
            window.validate();

            JSplitPane split = children(configure, JSplitPane.class).get(0);
            for (int divider : new int[]{split.getMinimumDividerLocation(), split.getMaximumDividerLocation()}) {
                split.setDividerLocation(divider);
                window.validate();
                for (JList<?> list : children(split, JList.class)) {
                    check(list.getParent().getHeight() >= 58, "Each list retains a usable viewport at minimum size");
                }
                List<JButton> actions = children(split, JButton.class).stream()
                        .filter(button -> button.getText() != null && !button.getText().isBlank())
                        .collect(java.util.stream.Collectors.toList());
                check(actions.size() == 5, "Both list toolbars expose their actions");
                for (JButton button : actions) {
                    check(button.getVisibleRect().contains(0, 0, button.getWidth(), button.getHeight())
                                    && button.getWidth() >= button.getPreferredSize().width,
                            button.getText() + " remains visible at the divider limit");
                }
                for (JLabel label : children(split, JLabel.class)) {
                    if ("Services".equals(label.getText()) || "Dependencies".equals(label.getText())) {
                        Component viewport = label.getLabelFor().getParent();
                        int viewportTop = SwingUtilities.convertPoint(viewport, 0, 0, configure).y;
                        check(bottomInConfigure(label) <= viewportTop,
                                label.getText() + " heading ends above its list viewport");
                    }
                }
            }

            JComboBox<?> picker = children(configure, JComboBox.class).get(0);
            int pickerBottom = bottomInConfigure(picker);
            for (JButton action : children(configure, JButton.class)) {
                if (List.of("New system", "Reload", "Save configuration").contains(action.getText())) {
                    check(bottomInConfigure(action) == pickerBottom,
                            action.getText() + " aligns with the bottom of the system picker");
                }
            }

            for (int index = 0; index < 50; index++) {
                monitorModel.showResult(observation(apiId, at(index), HealthCheckResult.Outcome.PASS));
            }
            tabs.setSelectedIndex(1);
            window.validate();
            var monitor = (MonitoringView) tabs.getSelectedComponent();
            JButton startAll = children(monitor, JButton.class).stream()
                    .filter(button -> "Start all".equals(button.getText())).findFirst().orElseThrow();
            check(startAll.getWidth() >= startAll.getPreferredSize().width
                            && startAll.getVisibleRect().contains(0, 0, startAll.getWidth(), startAll.getHeight()),
                    "The Start all label and button fit at the minimum window size");
            checkHistoryLayout(monitor);

            startAll.doClick(0);
            monitorModel.showError("A health check could not be completed.");
            window.validate();
            checkHistoryLayout(monitor);
        }

        private void checkHistoryLayout(MonitoringView monitor) {
            JComboBox<?> filter = children(monitor, JComboBox.class).stream()
                    .filter(picker -> "monitorHistoryFilter".equals(picker.getName())).findFirst().orElseThrow();
            JLabel count = children(monitor, JLabel.class).stream()
                    .filter(label -> "50 checks recorded".equals(label.getText())).findFirst().orElseThrow();
            var viewport = (JViewport) history.getParent();
            var header = history.getTableHeader();
            check(viewport.getHeight() >= 3 * history.getRowHeight()
                            && header.getHeight() >= header.getPreferredSize().height,
                    "Monitor keeps the history header and at least three rows visible at minimum size");
            check(filter.getHeight() >= filter.getPreferredSize().height
                            && count.getHeight() >= count.getPreferredSize().height
                            && count.getVisibleRect().contains(0, 0, count.getPreferredSize().width, count.getHeight()),
                    "The history filter and record count fit at minimum size");
            Rectangle filterBounds = SwingUtilities.convertRectangle(filter.getParent(), filter.getBounds(), monitor);
            Rectangle headerBounds = SwingUtilities.convertRectangle(header.getParent(), header.getBounds(), monitor);
            Rectangle rows = SwingUtilities.convertRectangle(viewport.getParent(), viewport.getBounds(), monitor);
            Rectangle countBounds = SwingUtilities.convertRectangle(count.getParent(), count.getBounds(), monitor);
            check(filterBounds.y + filterBounds.height <= headerBounds.y
                            && rows.y + rows.height <= countBounds.y,
                    "The filter, table and record count occupy separate vertical space");
        }

        void checkNewestAndAppendAnother() {
            checkNewestIsVisible();
            ((JViewport) history.getParent()).setViewPosition(new Point(0, 0));
            monitorModel.showResult(observation(apiId, at(50), HealthCheckResult.Outcome.PASS));
        }

        void checkNewestIsVisible() {
            JViewport viewport = (JViewport) history.getParent();
            check(history.getRowCount() >= 50 && viewport.getViewPosition().y > 0,
                    "Monitor scrolls toward the latest check");
            check(viewport.getViewRect().contains(history.getCellRect(history.getRowCount() - 1, 0, true)),
                    "The newest visible check is fully in the viewport");
        }

        private int bottomInConfigure(Component component) {
            return SwingUtilities.convertPoint(component, 0, component.getHeight(), configure).y;
        }
    }

    private static <T extends Component> List<T> children(Container parent, Class<T> type) {
        List<T> matches = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child)) {
                matches.add(type.cast(child));
            }
            if (child instanceof Container) {
                matches.addAll(children((Container) child, type));
            }
        }
        return matches;
    }
}
