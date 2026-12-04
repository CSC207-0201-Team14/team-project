package interface_adapter.recover_service;

import use_case.recover_service.RecoveryPreview;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;

/** Accumulates one serialized request's output and notifies observers once on the EDT. */
public final class RecoveryViewModel {
    public static final String RESULT = "result";

    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private final StringBuilder pendingText = new StringBuilder();
    private RecoveryPreview pendingPreview;
    private String text = "";
    private RecoveryPreview preview;

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }

    // Workers append before their completion stage finishes. The controller admits the
    // next request only after this request's output has been transferred on the EDT.
    void append(String line) {
        if (pendingText.length() > 0) {
            pendingText.append('\n');
        }
        pendingText.append(line);
    }

    void setPendingPreview(RecoveryPreview current) {
        pendingPreview = current;
    }

    void publish() {
        text = pendingText.toString();
        preview = pendingPreview;
        pendingText.setLength(0);
        pendingPreview = null;
        changes.firePropertyChange(RESULT, null, text);
    }

    public String text() { return text; }
    public RecoveryPreview preview() { return preview; }
}
