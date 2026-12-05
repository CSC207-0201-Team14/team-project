package interface_adapter.investigate_incident;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Display text for one opened incident, one field per section of the details panel.
 * The presenter writes every section, including what is unknown or unavailable, so the view only lays it out.
 * Ten sections are plain strings, so a positional constructor would let two of them be swapped without a
 * compile error; {@link Builder} names each section instead.
 * <p>
 * A section that is never set stays empty, so view tests can set only the sections they need. The presenter
 * must still set every section; IncidentPresenterChecks verifies that, because the compiler no longer does.
 * Empty text is allowed here because this is display data and an empty section is a valid display.
 * DiagnosticFinding and Incident keep their constructors instead: a missing value there breaks a domain
 * invariant, so it must be rejected rather than defaulted.
 */
public final class IncidentDetailsState {
    private final UUID incidentId;
    private final String title;
    private final String status;
    private final String timeline;
    private final String suspectedCause;
    private final String recordedFailures;
    private final String evidence;
    private final String potentialImpact;
    private final String nextSteps;
    private final List<RecoveryChoice> recoveryChoices;
    private final String recommendationNote;
    private final String history;

    private IncidentDetailsState(Builder builder) {
        this.incidentId = builder.incidentId;
        this.title = builder.title;
        this.status = builder.status;
        this.timeline = builder.timeline;
        this.suspectedCause = builder.suspectedCause;
        this.recordedFailures = builder.recordedFailures;
        this.evidence = builder.evidence;
        this.potentialImpact = builder.potentialImpact;
        this.nextSteps = builder.nextSteps;
        this.recoveryChoices = List.copyOf(builder.recoveryChoices);
        this.recommendationNote = builder.recommendationNote;
        this.history = builder.history;
    }

    /** Starts the details of one incident; every section starts empty until it is set. */
    public static Builder builder(UUID incidentId) {
        return new Builder(incidentId);
    }

    public UUID getIncidentId() { return incidentId; }
    public String getTitle() { return title; }
    /** The same status name the incident list shows, such as "Investigating". */
    public String getStatus() { return status; }
    /** When the incident was opened, investigated and resolved. */
    public String getTimeline() { return timeline; }
    public String getSuspectedCause() { return suspectedCause; }
    public String getRecordedFailures() { return recordedFailures; }
    public String getEvidence() { return evidence; }
    public String getPotentialImpact() { return potentialImpact; }
    public String getNextSteps() { return nextSteps; }

    /** Descriptions of the containers UC3 recommends recovering; empty when only manual steps apply. */
    public List<String> getRecommendedActions() {
        return recoveryChoices.stream().map(RecoveryChoice::description).collect(Collectors.toList());
    }

    public List<RecoveryChoice> getRecoveryChoices() { return recoveryChoices; }

    public static final class RecoveryChoice {
        private final UUID id;
        private final String description;

        public RecoveryChoice(UUID id, String description) {
            this.id = id;
            this.description = description;
        }

        public UUID id() { return id; }

        public String description() { return description; }

        @Override
        public String toString() { return description; }
    }

    /** Explains the recommendations, or that no recovery action is supported (extension 5a). */
    public String getRecommendationNote() { return recommendationNote; }

    public String getHistory() { return history; }

    /** Collects the sections of one incident's details. Each setter rejects null and returns this builder. */
    public static final class Builder {
        private final UUID incidentId;
        private String title = "";
        private String status = "";
        private String timeline = "";
        private String suspectedCause = "";
        private String recordedFailures = "";
        private String evidence = "";
        private String potentialImpact = "";
        private String nextSteps = "";
        private List<RecoveryChoice> recoveryChoices = List.of();
        private String recommendationNote = "";
        private String history = "";

        private Builder(UUID incidentId) {
            this.incidentId = Objects.requireNonNull(incidentId, "incidentId");
        }

        public Builder title(String value) {
            title = Objects.requireNonNull(value, "title");
            return this;
        }

        public Builder status(String value) {
            status = Objects.requireNonNull(value, "status");
            return this;
        }

        public Builder timeline(String value) {
            timeline = Objects.requireNonNull(value, "timeline");
            return this;
        }

        public Builder suspectedCause(String value) {
            suspectedCause = Objects.requireNonNull(value, "suspectedCause");
            return this;
        }

        public Builder recordedFailures(String value) {
            recordedFailures = Objects.requireNonNull(value, "recordedFailures");
            return this;
        }

        public Builder evidence(String value) {
            evidence = Objects.requireNonNull(value, "evidence");
            return this;
        }

        public Builder potentialImpact(String value) {
            potentialImpact = Objects.requireNonNull(value, "potentialImpact");
            return this;
        }

        public Builder nextSteps(String value) {
            nextSteps = Objects.requireNonNull(value, "nextSteps");
            return this;
        }

        /** The containers UC3 recommends recovering; the list is copied when the details are built. */
        public Builder recoveryChoices(List<RecoveryChoice> value) {
            recoveryChoices = Objects.requireNonNull(value, "recoveryChoices");
            return this;
        }

        public Builder recommendationNote(String value) {
            recommendationNote = Objects.requireNonNull(value, "recommendationNote");
            return this;
        }

        public Builder history(String value) {
            history = Objects.requireNonNull(value, "history");
            return this;
        }

        public IncidentDetailsState build() {
            return new IncidentDetailsState(this);
        }
    }
}
