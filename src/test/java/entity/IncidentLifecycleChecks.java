package entity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static support.Checks.check;
import static support.Checks.expect;
import static support.TestData.T0;
import static support.TestData.failure;
import static support.TestData.healthy;

/** Run directly with Java to check the lifecycle invariants of incidents and their findings. */
public final class IncidentLifecycleChecks {
    private static final Instant OPENED = T0;
    private static final UUID SERVICE = UUID.randomUUID();
    private static final FailureEvent FAILURE = failure(SERVICE, OPENED.minusSeconds(2));

    public static void main(String[] args) {
        rejectsFirstFailureAfterOpening();
        startsInvestigationOnlyOnceAndNotEarly();
        ignoresARepeatedFailure();
        rejectsEarlyOrReusedFindings();
        rejectsOutOfOrderResolution();
        requiresFindingEvidence();
        System.out.println("UC3 incident lifecycle checks passed");
    }

    private static void rejectsFirstFailureAfterOpening() {
        FailureEvent later = failure(SERVICE, OPENED.plusSeconds(1));
        expect(IllegalArgumentException.class, () -> open(later),
                "An incident cannot open before its first failure");
        check(open(failure(SERVICE, OPENED)).getOpenedAt().equals(OPENED),
                "A failure at the opening instant is accepted");
    }

    private static void startsInvestigationOnlyOnceAndNotEarly() {
        Incident open = open(FAILURE);
        expect(IllegalArgumentException.class, () -> open.startInvestigation(OPENED.minusSeconds(1)),
                "Investigation cannot begin before the incident opens");
        Incident investigating = open.startInvestigation(OPENED.plusSeconds(1));
        expect(IllegalStateException.class, () -> investigating.startInvestigation(OPENED.plusSeconds(2)),
                "Only an open incident can enter investigation");
        check(investigating.getInvestigatingAt().orElseThrow().equals(OPENED.plusSeconds(1)),
                "A rejected transition leaves the original investigation time");
    }

    private static void ignoresARepeatedFailure() {
        Incident open = open(FAILURE);
        Incident repeated = open.recordFailure(FAILURE);
        check(repeated == open && repeated.getFailures().size() == 1,
                "Recording the same failure again returns the incident unchanged");
        Incident extended = open.recordFailure(failure(SERVICE, OPENED.plusSeconds(1)));
        check(extended.getFailures().size() == 2, "A new failure is still recorded");
    }

    private static void rejectsEarlyOrReusedFindings() {
        Incident open = open(FAILURE);
        DiagnosticFinding early = finding(UUID.randomUUID(), OPENED.minusSeconds(1));
        expect(IllegalArgumentException.class, () -> open.updateAssessment(Set.of(), List.of(early)),
                "A finding cannot predate the incident");

        DiagnosticFinding first = finding(UUID.randomUUID(), OPENED);
        Incident assessed = open.updateAssessment(Set.of(), List.of(first));
        DiagnosticFinding reused = finding(first.getId(), OPENED.plusSeconds(1));
        expect(IllegalArgumentException.class, () -> assessed.updateAssessment(Set.of(), List.of(reused)),
                "A later assessment cannot reuse an earlier finding ID");
        DiagnosticFinding twin = finding(UUID.randomUUID(), OPENED);
        expect(IllegalArgumentException.class, () -> open.updateAssessment(Set.of(), List.of(twin, twin)),
                "One assessment cannot list the same finding twice");
        check(assessed.getFindingHistory().equals(List.of(first)),
                "Rejected assessments leave the finding history unchanged");
    }

    private static void rejectsOutOfOrderResolution() {
        Instant investigating = OPENED.plusSeconds(5);
        Incident incident = open(FAILURE).startInvestigation(investigating)
                .updateAssessment(Set.of(), List.of(finding(UUID.randomUUID(), OPENED.plusSeconds(6))));
        Map<UUID, ServiceHealth> recovered = Map.of(SERVICE, healthy(SERVICE, OPENED.plusSeconds(8)));

        expect(IllegalArgumentException.class,
                () -> incident.resolve(OPENED.plusSeconds(8), OPENED.minusSeconds(1), recovered),
                "Verification cannot start before the incident opens");
        expect(IllegalArgumentException.class,
                () -> incident.resolve(OPENED.plusSeconds(7), OPENED.plusSeconds(8), recovered),
                "Resolution cannot precede the start of verification");
        expect(IllegalArgumentException.class,
                () -> incident.resolve(OPENED.plusSeconds(4), OPENED.plusSeconds(1), recovered),
                "Resolution cannot precede the investigation");
        expect(IllegalArgumentException.class,
                () -> incident.resolve(OPENED.plusSeconds(5), OPENED.plusSeconds(5), recovered),
                "Resolution cannot precede a recorded finding");

        Incident resolved = incident.resolve(OPENED.plusSeconds(8), OPENED.plusSeconds(6), recovered);
        check(resolved.getStatus() == Incident.Status.RESOLVED, "Timestamps in order allow resolution");
    }

    private static void requiresFindingEvidence() {
        UUID id = UUID.randomUUID();
        List<UUID> evidence = List.of(FAILURE.getEvidence().get(0).getId());
        expect(IllegalArgumentException.class, () -> new DiagnosticFinding(id, " ", SERVICE, OPENED,
                Optional.empty(), evidence, List.of(), "Explained", List.of()), "A finding needs a rule ID");
        expect(IllegalArgumentException.class, () -> new DiagnosticFinding(id, "rule", SERVICE, OPENED,
                Optional.empty(), evidence, List.of(), " ", List.of()), "A finding needs an explanation");
        expect(IllegalArgumentException.class, () -> new DiagnosticFinding(id, "rule", SERVICE, OPENED,
                Optional.empty(), List.of(), List.of(), "Explained", List.of()), "A finding needs evidence");
        check(new DiagnosticFinding(id, "rule", SERVICE, OPENED, Optional.empty(), evidence, List.of(),
                "Explained", List.of()).getObservationIds().equals(evidence), "A complete finding is accepted");
    }

    private static Incident open(FailureEvent first) {
        return Incident.open(UUID.randomUUID(), UUID.randomUUID(), OPENED, first);
    }

    private static DiagnosticFinding finding(UUID id, Instant createdAt) {
        return new DiagnosticFinding(id, "observed-failure", SERVICE, createdAt, Optional.empty(),
                List.of(FAILURE.getEvidence().get(0).getId()), List.of(), "A failure was recorded.",
                List.of("Inspect the service."));
    }
}
