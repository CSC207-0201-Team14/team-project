package view;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.WindowConstants;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** The application window: tabs for configuration, monitoring, and incidents. Closing asks the panels first, then releases resources. */
public final class SentinelWindow extends JFrame {
    public SentinelWindow(JComponent configure, JComponent monitor, JComponent incidents,
                          BooleanSupplier canClose, Runnable onClosed) {
        super("Sentinel");
        Objects.requireNonNull(canClose, "canClose");
        Objects.requireNonNull(onClosed, "onClosed");

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Configure", null, configure, "Use Case 1: configure a monitored system");
        tabs.addTab("Monitor", null, monitor, "Use Case 2: monitor service health");
        tabs.addTab("Incidents & Recovery", null, incidents, "Investigate incidents and recover services");
        tabs.setBackground(SentinelStyle.CANVAS);
        tabs.setForeground(SentinelStyle.TEXT);
        setContentPane(tabs);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (canClose.getAsBoolean()) {
                    dispose();
                }
            }

            @Override
            public void windowClosed(WindowEvent event) {
                onClosed.run();
            }
        });
        // Realize the frame before measuring so the native title bar and borders count.
        pack();
        Dimension minimum = tabs.getMinimumSize();
        Insets frameInsets = getInsets();
        int minWidth = Math.max(900, minimum.width + frameInsets.left + frameInsets.right);
        int minHeight = Math.max(540, minimum.height + frameInsets.top + frameInsets.bottom);
        setMinimumSize(new Dimension(minWidth, minHeight));
        setSize(Math.max(1120, minWidth), Math.max(700, minHeight));
        setLocationByPlatform(true);
    }
}
