package view;

import javax.swing.JPanel;
import java.awt.Component;
import java.util.List;

/** Dialogs opened by the Configure panel. */
interface ConfigurationDialogs {
    void showError(Component parent, String message);

    void showSkippedFiles(Component parent, List<String> filenames);

    boolean confirmDiscard(Component parent);

    boolean confirmDependency(Component parent, JPanel form);
}
