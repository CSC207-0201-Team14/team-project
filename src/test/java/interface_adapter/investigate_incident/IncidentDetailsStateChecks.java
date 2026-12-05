package interface_adapter.investigate_incident;

import interface_adapter.investigate_incident.IncidentDetailsState.RecoveryChoice;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static support.Checks.check;
import static support.Checks.expect;

public final class IncidentDetailsStateChecks {
    private IncidentDetailsStateChecks() {
    }

    public static void main(String[] args) {
        mapsEachSectionToItsOwnGetter();
        leavesUnsetSectionsEmpty();
        copiesRecoveryChoices();
        rejectsMissingValues();
        System.out.println("UC3 incident details state checks passed");
    }

    private static void mapsEachSectionToItsOwnGetter() {
        UUID id = UUID.randomUUID();
        RecoveryChoice choice = new RecoveryChoice(UUID.randomUUID(), "Restart inventory");
        IncidentDetailsState state = IncidentDetailsState.builder(id)
                .title("title").status("status").timeline("timeline").suspectedCause("cause")
                .recordedFailures("failures").evidence("evidence").potentialImpact("impact")
                .nextSteps("next").recoveryChoices(List.of(choice)).recommendationNote("note")
                .history("history").build();

        check(state.getIncidentId().equals(id), "The incident ID is kept");
        check(state.getTitle().equals("title"), "Title goes to the title section");
        check(state.getStatus().equals("status"), "Status goes to the status section");
        check(state.getTimeline().equals("timeline"), "Timeline goes to the timeline section");
        check(state.getSuspectedCause().equals("cause"), "Suspected cause goes to its own section");
        check(state.getRecordedFailures().equals("failures"), "Recorded failures go to their own section");
        check(state.getEvidence().equals("evidence"), "Evidence goes to the evidence section");
        check(state.getPotentialImpact().equals("impact"), "Potential impact goes to its own section");
        check(state.getNextSteps().equals("next"), "Next steps go to their own section");
        check(state.getRecoveryChoices().equals(List.of(choice)), "Recovery choices are kept");
        check(state.getRecommendedActions().equals(List.of("Restart inventory")),
                "Recommended actions list the choice descriptions");
        check(state.getRecommendationNote().equals("note"), "The recommendation note is kept");
        check(state.getHistory().equals("history"), "History goes to the history section");
    }

    private static void leavesUnsetSectionsEmpty() {
        IncidentDetailsState state = IncidentDetailsState.builder(UUID.randomUUID()).status("Investigating").build();

        check(state.getStatus().equals("Investigating"), "A set section keeps its text");
        for (String section : List.of(state.getTitle(), state.getTimeline(), state.getSuspectedCause(),
                state.getRecordedFailures(), state.getEvidence(), state.getPotentialImpact(), state.getNextSteps(),
                state.getRecommendationNote(), state.getHistory())) {
            check(section.isEmpty(), "A section that is never set is empty");
        }
        check(state.getRecoveryChoices().isEmpty(), "No recovery choices are offered unless set");
    }

    private static void copiesRecoveryChoices() {
        List<RecoveryChoice> choices = new ArrayList<>();
        choices.add(new RecoveryChoice(UUID.randomUUID(), "Restart inventory"));
        IncidentDetailsState.Builder builder = IncidentDetailsState.builder(UUID.randomUUID()).recoveryChoices(choices);
        IncidentDetailsState state = builder.build();
        choices.add(new RecoveryChoice(UUID.randomUUID(), "Restart orders"));

        check(state.getRecoveryChoices().size() == 1, "Later changes to the caller's list do not reach the state");
        expect(UnsupportedOperationException.class, () -> state.getRecoveryChoices().clear(),
                "The state's recovery choices cannot be changed");
    }

    private static void rejectsMissingValues() {
        expect(NullPointerException.class, () -> IncidentDetailsState.builder(null),
                "Details require an incident ID");
        IncidentDetailsState.Builder builder = IncidentDetailsState.builder(UUID.randomUUID());
        expect(NullPointerException.class, () -> builder.evidence(null), "A section cannot be null");
        expect(NullPointerException.class, () -> builder.recoveryChoices(null), "Recovery choices cannot be null");
    }
}
