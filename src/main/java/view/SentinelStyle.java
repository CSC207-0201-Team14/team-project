package view;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.border.Border;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;

/** Shared colors and Swing components for the Sentinel screens. */
public final class SentinelStyle {
    public static final Color CANVAS = new Color(0xEEF4F4);
    public static final Color SURFACE = Color.WHITE;
    public static final Color BORDER = new Color(0xC8D6D5);
    public static final Color TEXT = new Color(0x172B30);
    public static final Color MUTED = new Color(0x4C6268);
    public static final Color SELECTED = new Color(0xE0F1EE);
    public static final Color TEAL = new Color(0x16695F);

    public static final Color SUCCESS = new Color(0x16624D);
    public static final Color WARNING = new Color(0x805511);
    public static final Color ERROR = new Color(0x9B293A);

    private SentinelStyle() {
    }

    public static JPanel card(LayoutManager layout) {
        JPanel card = surface(layout);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), inset(12, 14)));
        return card;
    }

    public static JPanel section(String title, JComponent content) {
        JPanel card = card(new BorderLayout(0, 8));
        card.add(heading(title), BorderLayout.NORTH);
        card.add(content, BorderLayout.CENTER);
        return card;
    }

    public static JPanel fieldGroup(String title, JComponent field) {
        JPanel group = new JPanel(new BorderLayout(0, 4));
        group.setOpaque(false);
        JLabel caption = new JLabel(title);
        label(caption);
        caption.setLabelFor(field);
        field(field);
        group.add(caption, BorderLayout.NORTH);
        group.add(field, BorderLayout.CENTER);
        return group;
    }

    public static JPanel surface(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(SURFACE);
        return panel;
    }

    public static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 16f));
        label.setForeground(TEXT);
        return label;
    }

    static void label(JLabel label) {
        label.setForeground(MUTED);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
    }

    public static Border inset(int vertical, int horizontal) {
        return BorderFactory.createEmptyBorder(vertical, horizontal, vertical, horizontal);
    }

    static Border divider(int top, int bottom) {
        return BorderFactory.createMatteBorder(top, 0, bottom, 0, BORDER);
    }

    static void field(JComponent field) {
        field.setBackground(SURFACE);
        field.setForeground(TEXT);
    }

    public static JScrollPane scroll(JComponent content) {
        JScrollPane pane = new JScrollPane(content);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.getViewport().setBackground(SURFACE);
        return pane;
    }

    public static JButton primaryButton(String text) {
        return button(text, true);
    }

    public static JButton secondaryButton(String text) {
        return button(text, false);
    }

    private static JButton button(String text, boolean primary) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D paint = (Graphics2D) graphics.create();
                try {
                    paint.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    paint.setColor(buttonFill(primary));
                    paint.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                    if (!primary) {
                        paint.setColor(BORDER);
                        paint.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                    }
                    if (isFocusOwner()) {
                        paint.setColor(primary ? Color.WHITE : TEAL);
                        paint.drawRoundRect(3, 3, getWidth() - 7, getHeight() - 7, 8, 8);
                    }
                } finally {
                    paint.dispose();
                }
                super.paintComponent(graphics);
            }

            private Color buttonFill(boolean highlighted) {
                if (!isEnabled()) {
                    return highlighted ? new Color(0xD3DFDE) : CANVAS;
                }
                if (getModel().isPressed()) {
                    return highlighted ? TEAL.darker() : BORDER;
                }
                if (getModel().isRollover()) {
                    return highlighted ? new Color(0x10564E) : SELECTED;
                }
                return highlighted ? TEAL : SURFACE;
            }
        };
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setForeground(primary ? Color.WHITE : TEXT);
        button.setFont(button.getFont().deriveFont(primary ? Font.BOLD : Font.PLAIN));
        button.setBorder(inset(8, primary ? 15 : 12));
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        return button;
    }
}
