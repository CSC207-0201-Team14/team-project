package view;

import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.Component;
import java.util.List;

final class SwingConfigurationDialogs implements ConfigurationDialogs {
    @Override
    public void showError(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "Configuration error", JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void showSkippedFiles(Component parent, List<String> filenames) {
        JTextArea files = new JTextArea(String.join("\n", filenames), Math.min(filenames.size(), 8), 42);
        files.setEditable(false);
        files.setCaretPosition(0);
        JOptionPane.showMessageDialog(parent,
                new Object[]{"These configuration files were skipped:", new JScrollPane(files)},
                "Configuration warning", JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public boolean confirmDiscard(Component parent) {
        return JOptionPane.showConfirmDialog(parent, "Discard unsaved changes?", "Unsaved changes",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    @Override
    public boolean confirmDependency(Component parent, JPanel form) {
        return JOptionPane.showConfirmDialog(parent, form, "Add dependency", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }
}
