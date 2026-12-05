package interface_adapter.recover_service;

import use_case.recover_service.RecoveryProposal;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;

/** Accumulates one serialized request's output and notifies observers once on the EDT. */
public final class RecoveryViewModel {
    public static final String RESULT = "result";

    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private final StringBuilder pendingText = new StringBuilder();
    private RecoveryProposal pendingProposal;
    private String text = "";
    private RecoveryProposal proposal;
    private volatile boolean closed;

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        changes.removePropertyChangeListener(listener);
    }

    /** Called on the EDT when the UI closes. Output still arriving from accepted work is discarded. */
    public void close() {
        closed = true;
    }

    // Workers append before their request completes. The controller admits the next request only after
    // the presenter's publish for this request has run on the EDT.
    void append(String line) {
        if (pendingText.length() > 0) {
            pendingText.append('\n');
        }
        pendingText.append(line);
    }

    void setPendingProposal(RecoveryProposal current) {
        pendingProposal = current;
    }

    void publish() {
        String published = pendingText.toString();
        RecoveryProposal publishedProposal = pendingProposal;
        pendingText.setLength(0);
        pendingProposal = null;
        if (closed) {
            return;
        }
        text = published;
        proposal = publishedProposal;
        changes.firePropertyChange(RESULT, null, text);
    }

    public String text() { return text; }
    public RecoveryProposal proposal() { return proposal; }
}
