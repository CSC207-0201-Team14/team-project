package use_case.investigate_incident;

import entity.Dependency;
import entity.DiagnosticFinding;
import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.Incident;
import entity.MonitoredSystem;
import entity.MonitoringTarget;
import entity.Service;
import use_case.shared.ConfigurationSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import support.TestData;

import static support.Checks.check;
import static support.Checks.expect;
import static support.TestData.at;

/** Run explicitly after mvn test-compile, following the existing test convention. */
public final class IncidentDiagnosisChecks {
    private static final Clock CLOCK = Clock.fixed(at(100), ZoneOffset.UTC);
    private static final Duration WINDOW = Duration.ofSeconds(60);

    public static void main(String[] args) {
        explainsDependencyAndPotentialImpact();
        handlesUnknownUnavailableAndStaleEvidence();
        traversesCyclesAndRetainsAlternatives();
        correlatesConservatively();
        verifiesInteractorWithRealStrategies();
        handlesRedeliveryAfterResolution();
        comparesWhenFailuresStartedNotLatestChecks();
        recoveredServicesNoLongerExplainOrAffectOthers();
        skipsResolvedIncidentsWhenCorrelating();
        rejectsNonPositiveEvidenceWindows();
        System.out.println("UC3 diagnosis checks passed");
    }

    /** A recorded failure stays in the incident after its service recovers, but no longer supports conclusions. */
    private static void recoveredServicesNoLongerExplainOrAffectOthers() {
        Fixture fixture = new Fixture();
        FailureEvent db = failure(fixture.db, 70);
        FailureEvent api = failure(fixture.api, 80);
        List<DiagnosticSnapshot> snapshots = List.of(fixture.snapshot(List.of(db, api), List.of()),
                fixture.snapshot(List.of(db, api), List.of(result(fixture.db, 90, HealthCheckResult.Outcome.PASS))),
                fixture.snapshot(List.of(db, api), List.of(result(fixture.db, 70, HealthCheckResult.Outcome.PASS))),
                fixture.snapshot(List.of(db, api),
                        List.of(result(fixture.api, 90, HealthCheckResult.Outcome.MONITORING_ERROR))));
        for (DiagnosticSnapshot snapshot : snapshots) {
            for (UUID service : List.of(fixture.api, fixture.db, fixture.web)) {
                check(snapshot.failureOnset(service).isPresent() == snapshot.currentFailure(service).isPresent(),
                        "A failure onset exists exactly when the service is currently failing");
            }
        }

        DiagnosticRule impactRule = new PotentialImpactRule(UUID::randomUUID);
        check(!impactRule.evaluate(fixture.snapshot(List.of(db), List.of())).isEmpty(),
                "A failing DB puts its dependents at risk");
        check(impactRule.evaluate(fixture.snapshot(List.of(db),
                        List.of(result(fixture.db, 90, HealthCheckResult.Outcome.PASS)))).isEmpty(),
                "A recovered DB no longer puts its dependents at risk");

        DiagnosticRule dependencyRule = new DependencyFailureRule(UUID::randomUUID);
        check(dependencyRule.evaluate(fixture.snapshot(List.of(db, api),
                        List.of(result(fixture.api, 90, HealthCheckResult.Outcome.PASS)))).isEmpty(),
                "A recovered dependent needs no explanation, even while its dependency still fails");
    }

    private static void skipsResolvedIncidentsWhenCorrelating() {
        Fixture fixture = new Fixture();
        FailureEvent dbFailure = failure(fixture.db, 70);
        FailureEvent apiFailure = failure(fixture.api, 80);
        DiagnosticSnapshot snapshot = fixture.snapshot(List.of(dbFailure, apiFailure), List.of());
        IncidentCorrelationPolicy policy = new DependencyIncidentCorrelationPolicy();
        Incident open = Incident.open(UUID.randomUUID(), fixture.systemId, at(70), dbFailure);
        check(policy.select(fixture.input(apiFailure), snapshot, List.of(open)).orElseThrow() == open,
                "An unresolved incident with a related failure is selected");
        Incident resolved = open.resolve(at(72), at(71), Map.of(fixture.db, TestData.healthy(fixture.db, at(72))));
        check(policy.select(fixture.input(apiFailure), snapshot, List.of(resolved)).isEmpty(),
                "A resolved incident is never selected, even if passed in as unresolved");
    }

    private static void rejectsNonPositiveEvidenceWindows() {
        for (Duration window : List.of(Duration.ZERO, Duration.ofSeconds(-1))) {
            Fixture fixture = new Fixture();
            expect(IllegalArgumentException.class, () -> new DiagnosticSnapshot(fixture.configuration, List.of(),
                    List.of(), CLOCK.instant(), window), "A snapshot needs a positive evidence window");
            expect(IllegalArgumentException.class, () -> new RuleBasedIncidentAssessment(
                    new DependencyIncidentCorrelationPolicy(), List.of(), CLOCK, UUID::randomUUID, window),
                    "An assessment needs a positive evidence window");
        }
    }

    private static void explainsDependencyAndPotentialImpact() {
        Fixture fixture = new Fixture();
        FailureEvent db = failure(fixture.db, 70);
        FailureEvent api = failure(fixture.api, 80);
        DiagnosticSnapshot snapshot = fixture.snapshot(List.of(db, api), List.of());
        List<DiagnosticFinding> findings = new DependencyFailureRule(UUID::randomUUID).evaluate(snapshot);
        check(findings.size() == 1, "Dependent failure has one supported cause");
        DiagnosticFinding finding = findings.get(0);
        check(finding.getAffectedServiceId().equals(fixture.api)
                && finding.getSuspectedCauseServiceId().orElseThrow().equals(fixture.db), "Direction is dependent to required");
        check(Set.copyOf(finding.getObservationIds()).equals(Set.of(
                db.getEvidence().get(0).getId(), api.getEvidence().get(0).getId())), "Both failed checks are retained");
        check(finding.getDependencyEvidence().equals(List.of(fixture.apiToDb)), "Dependency edge is retained");
        check(!finding.getNextSteps().isEmpty(), "Diagnosis includes troubleshooting guidance");
        List<DiagnosticFinding> impacts = new PotentialImpactRule(UUID::randomUUID).evaluate(snapshot);
        check(impacts.size() == 2 && impacts.stream().allMatch(item -> item.getAffectedServiceId().equals(fixture.web)),
                "Web is potentially affected through API and DB, without becoming an observed failure");
        List<DiagnosticFinding> reordered = new DependencyFailureRule(UUID::randomUUID)
                .evaluate(fixture.snapshot(List.of(api, db), List.of()));
        check(reordered.size() == findings.size()
                && reordered.get(0).getObservationIds().equals(finding.getObservationIds()),
                "Input order preserves the diagnosis and evidence order");
    }

    /** Services are polled on their own schedules, so the latest failed checks can arrive in either order. */
    private static void comparesWhenFailuresStartedNotLatestChecks() {
        Fixture fixture = new Fixture();
        DiagnosticRule dependencyRule = new DependencyFailureRule(UUID::randomUUID);
        HealthCheckResult apiStart = result(fixture.api, 70, HealthCheckResult.Outcome.FAIL);
        HealthCheckResult dbStart = result(fixture.db, 71, HealthCheckResult.Outcome.FAIL);
        HealthCheckResult apiLatest = result(fixture.api, 84, HealthCheckResult.Outcome.FAIL);
        HealthCheckResult dbLatest = result(fixture.db, 85, HealthCheckResult.Outcome.FAIL);
        FailureEvent api = failure(fixture.api, 72);
        FailureEvent db = failure(fixture.db, 73);
        DiagnosticSnapshot interleaved = fixture.snapshot(List.of(api, db),
                List.of(apiStart, dbStart, apiLatest, dbLatest));
        check(interleaved.failureOnset(fixture.db).orElseThrow() == dbStart
                        && interleaved.failureOnset(fixture.api).orElseThrow() == apiStart,
                "The onset is the first failed check of the current failure");
        List<DiagnosticFinding> findings = dependencyRule.evaluate(interleaved);
        check(findings.size() == 1 && findings.get(0).getSuspectedCauseServiceId().orElseThrow().equals(fixture.db),
                "A required service whose latest check is later, but which started failing first, stays the cause");
        check(Set.copyOf(findings.get(0).getObservationIds()).equals(Set.of(apiStart.getId(), apiLatest.getId(),
                        dbStart.getId(), dbLatest.getId())),
                "The finding cites when each failure started and the latest failed checks");

        DiagnosticSnapshot fullIntervalLater = fixture.snapshot(List.of(api, failure(fixture.db, 85)),
                List.of(apiStart, apiLatest, result(fixture.db, 80, HealthCheckResult.Outcome.FAIL)));
        check(dependencyRule.evaluate(fullIntervalLater).isEmpty(),
                "A required service that started failing a full check interval later is not a suspected cause");
        DiagnosticSnapshot withinInterval = fixture.snapshot(List.of(api, failure(fixture.db, 85)),
                List.of(apiStart, apiLatest, result(fixture.db, 79, HealthCheckResult.Outcome.FAIL)));
        check(dependencyRule.evaluate(withinInterval).size() == 1,
                "Detection up to one check interval later still allows the required service to have failed first");

        DiagnosticSnapshot restarted = fixture.snapshot(List.of(api, failure(fixture.db, 85)), List.of(apiStart,
                apiLatest, result(fixture.db, 50, HealthCheckResult.Outcome.FAIL),
                result(fixture.db, 60, HealthCheckResult.Outcome.PASS),
                result(fixture.db, 82, HealthCheckResult.Outcome.FAIL)));
        check(restarted.failureOnset(fixture.db).orElseThrow().getTimestamp().equals(at(82))
                        && dependencyRule.evaluate(restarted).isEmpty(),
                "A passing check restarts the failure, so an earlier failure cannot make it the cause");
        DiagnosticSnapshot errorBetween = fixture.snapshot(List.of(api, db), List.of(apiStart, apiLatest, dbStart,
                result(fixture.db, 78, HealthCheckResult.Outcome.MONITORING_ERROR), dbLatest));
        check(errorBetween.failureOnset(fixture.db).orElseThrow() == dbStart
                        && dependencyRule.evaluate(errorBetween).size() == 1,
                "A monitoring error neither starts nor ends the failure");
    }

    private static void handlesUnknownUnavailableAndStaleEvidence() {
        Fixture fixture = new Fixture();
        FailureEvent api = failure(fixture.api, 80);
        FailureEvent db = failure(fixture.db, 70);
        DiagnosticRule dependencyRule = new DependencyFailureRule(UUID::randomUUID);
        DiagnosticSnapshot alone = fixture.snapshot(List.of(api), List.of());
        check(dependencyRule.evaluate(alone).isEmpty(), "Missing dependency observations cannot establish a cause");
        DiagnosticFinding unknown = new ObservedFailureRule(UUID::randomUUID).evaluate(alone).get(0);
        check(unknown.getSuspectedCauseServiceId().isEmpty() && !unknown.getObservationIds().isEmpty(),
                "Unknown cause retains the observed failure evidence");
        check(!unknown.getExplanation().contains("No dependencies are configured"),
                "A system with configured dependencies is not described as having none");
        for (HealthCheckResult.Outcome outcome : List.of(HealthCheckResult.Outcome.PASS,
                HealthCheckResult.Outcome.MONITORING_ERROR)) {
            DiagnosticSnapshot recovered = fixture.snapshot(List.of(api, db), List.of(result(fixture.db, 90, outcome)));
            check(dependencyRule.evaluate(recovered).isEmpty(), "Latest pass/error removes the dependency hypothesis");
        }
        check(dependencyRule.evaluate(fixture.snapshot(List.of(api, failure(fixture.db, 10)), List.of())).isEmpty(),
                "Stale dependency evidence cannot establish a current cause");
        check(dependencyRule.evaluate(fixture.snapshot(List.of(api, failure(fixture.db, 90)), List.of())).isEmpty(),
                "A later dependency failure cannot explain an earlier dependent check");
        DiagnosticSnapshot conflict = fixture.snapshot(List.of(api, db),
                List.of(result(fixture.db, 70, HealthCheckResult.Outcome.PASS)));
        check(dependencyRule.evaluate(conflict).isEmpty(), "Conflicting same-time outcomes leave the cause uncertain");
        MonitoredSystem roster = new MonitoredSystem(fixture.systemId, "Orders", "", fixture.services, List.of());
        DiagnosticSnapshot noEdges = new DiagnosticSnapshot(ConfigurationSnapshot.available(roster),
                List.of(api, db), List.of(), CLOCK.instant(), WINDOW);
        check(dependencyRule.evaluate(noEdges).isEmpty()
                && new PotentialImpactRule(UUID::randomUUID).evaluate(noEdges).isEmpty(),
                "Without configured dependencies, no graph-based conclusion is drawn");
        List<DiagnosticFinding> observed = new ObservedFailureRule(UUID::randomUUID).evaluate(noEdges);
        check(observed.size() == 2 && observed.stream().allMatch(finding -> finding.getExplanation()
                        .contains("No dependencies are configured for this system")),
                "3a: the missing dependency analysis is explained while observed failures are kept");
    }

    private static void traversesCyclesAndRetainsAlternatives() {
        Fixture fixture = new Fixture();
        List<Dependency> edges = new ArrayList<>(fixture.edges);
        edges.add(new Dependency(UUID.randomUUID(), fixture.db, fixture.web));
        ConfigurationSnapshot cyclic = ConfigurationSnapshot.available(new MonitoredSystem(fixture.systemId,
                "Cycle", "", fixture.services, edges));
        DependencyGraph graph = new DependencyGraph(edges);
        check(graph.path(fixture.web, fixture.db).orElseThrow().size() == 2, "Transitive path retains both edges");
        check(graph.path(fixture.api, fixture.other).isEmpty(), "Cycle traversal terminates for unreachable targets");
        DiagnosticSnapshot snapshot = new DiagnosticSnapshot(cyclic, List.of(failure(fixture.web, 90),
                failure(fixture.api, 80), failure(fixture.db, 70)), List.of(), CLOCK.instant(), WINDOW);
        List<DiagnosticFinding> findings = new DependencyFailureRule(UUID::randomUUID).evaluate(snapshot);
        check(findings.stream().filter(item -> item.getAffectedServiceId().equals(fixture.web)).count() == 2,
                "Multiple supported hypotheses remain visible instead of selecting a proven root cause");
    }

    private static void correlatesConservatively() {
        Fixture fixture = new Fixture();
        IncidentAssessment assessment = fixture.assessment();
        FailureEvent dbFailure = failure(fixture.db, 70);
        Incident db = assessment.assess(fixture.input(dbFailure), fixture.configuration, List.of());
        FailureEvent apiFailure = failure(fixture.api, 80);
        Incident grouped = assessment.assess(fixture.input(apiFailure), fixture.configuration, List.of(db));
        check(grouped.getId().equals(db.getId()) && grouped.getFailures().size() == 2,
                "Directed dependency plus current failed evidence supports grouping");
        check(grouped.getFindingHistory().size() > db.getFindingHistory().size()
                && grouped.getFindingHistory().containsAll(db.getFindingHistory()), "Reassessment preserves history");
        check(assessment.assess(fixture.input(apiFailure), fixture.configuration, List.of(grouped)) == grouped,
                "Retry of an event is idempotent, including finding history");
        Incident unrelated = assessment.assess(fixture.input(failure(fixture.other, 80)), fixture.configuration, List.of(db));
        check(!unrelated.getId().equals(db.getId()), "Simultaneous unrelated failures stay separate");
        Incident anotherDb = Incident.open(UUID.randomUUID(), fixture.systemId, CLOCK.instant(), failure(fixture.db, 75));
        Incident ambiguous = assessment.assess(fixture.input(apiFailure), fixture.configuration, List.of(db, anotherDb));
        check(!ambiguous.getId().equals(db.getId()) && !ambiguous.getId().equals(anotherDb.getId()),
                "Ambiguous matches do not arbitrarily choose an incident");
        FailureInput afterRecovery = new FailureInput(fixture.systemId, apiFailure,
                List.of(result(fixture.db, 90, HealthCheckResult.Outcome.PASS)));
        check(!assessment.assess(afterRecovery, fixture.configuration, List.of(db)).getId().equals(db.getId()),
                "Partially recovered dependencies cannot support grouping");
        FailureInput flapping = new FailureInput(fixture.systemId, failure(fixture.db, 90),
                List.of(result(fixture.db, 80, HealthCheckResult.Outcome.PASS)));
        check(!assessment.assess(flapping, fixture.configuration, List.of(db)).getId().equals(db.getId()),
                "A recovery between same-service failures starts a separate incident");
        Incident stale = Incident.open(UUID.randomUUID(), fixture.systemId, at(10), failure(fixture.db, 10));
        check(!assessment.assess(fixture.input(apiFailure), fixture.configuration, List.of(stale)).getId().equals(stale.getId()),
                "Old unresolved evidence cannot support grouping");
        Incident foreign = Incident.open(UUID.randomUUID(), UUID.randomUUID(), CLOCK.instant(), dbFailure);
        check(!assessment.assess(fixture.input(apiFailure), fixture.configuration, List.of(foreign)).getId().equals(foreign.getId()),
                "Correlation is scoped to the configured system");
        MonitoredSystem roster = new MonitoredSystem(fixture.systemId, "Orders", "", fixture.services, List.of());
        check(!assessment.assess(fixture.input(apiFailure), ConfigurationSnapshot.available(roster), List.of(db))
                        .getId().equals(db.getId()),
                "Without configured dependencies, failures of different services are not grouped");
        FailureInput errorThenFailure = new FailureInput(fixture.systemId, failure(fixture.db, 90),
                List.of(result(fixture.db, 80, HealthCheckResult.Outcome.MONITORING_ERROR)));
        Incident afterError = assessment.assess(errorThenFailure, fixture.configuration, List.of(db));
        check(afterError.getId().equals(db.getId()) && afterError.getFailures().size() == 2,
                "FAIL, MONITORING_ERROR, FAIL remains one incident");
        FailureInput errorIsLatest = new FailureInput(fixture.systemId, apiFailure,
                List.of(result(fixture.db, 90, HealthCheckResult.Outcome.MONITORING_ERROR)));
        check(!assessment.assess(errorIsLatest, fixture.configuration, List.of(db)).getId().equals(db.getId()),
                "A dependency whose latest health is unknown cannot support grouping");
    }

    private static void verifiesInteractorWithRealStrategies() {
        Fixture fixture = new Fixture();
        InMemoryIncidentRepository repository = new InMemoryIncidentRepository();
        RecordingOutput output = new RecordingOutput();
        IncidentInputBoundary boundary = new IncidentInteractor(id -> Optional.of(fixture.configuration),
                (services, ids) -> Map.of(), repository, fixture.assessment(),
                new RecoveryRecommendationProvider(), CLOCK, output);
        FailureInput db = fixture.input(failure(fixture.db, 70));
        boundary.processFailure(db);
        UUID incidentId = output.processed.getId();
        check(output.processed.getPotentiallyAffectedServiceIds().equals(Set.of(fixture.api, fixture.web)),
                "Potential impact is derived separately from observed failures");
        boundary.processFailure(fixture.input(failure(fixture.api, 80)));
        check(boundary.processFailure(db) == FailureProcessingResult.PROCESSED,
                "Redelivering a stored event with real strategies reports PROCESSED");
        boundary.openIncident(incidentId);
        check(output.details.getIncident().getFailingServiceIds().equals(Set.of(fixture.db, fixture.api)),
                "Real strategies work through the normal input boundary and repository");
        check(output.details.getMissingObservationIds().isEmpty(), "Failure evidence supports diagnosis detail lookup");
        check(output.details.getIncident().getStatus() == Incident.Status.INVESTIGATING,
                "Opening starts investigation without resolving the incident");
        boundary.processFailure(fixture.input(failure(fixture.api, 85)));
        check(output.errors.isEmpty(), "Valid deliveries present no errors");
        check(boundary.processFailure(fixture.input(failure(fixture.api, 150))) == FailureProcessingResult.REJECTED
                && output.errors.size() == 1 && output.error.startsWith("Failure input could not be assessed"),
                "A failure after the assessment time is rejected and presented instead of escaping");
        check(repository.findById(incidentId).orElseThrow().getStatus() == Incident.Status.INVESTIGATING
                && output.processed.getId().equals(incidentId),
                "Later correlated failures keep the incident under investigation");
        check(repository.findUnresolvedBySystemId(fixture.systemId).size() == 1, "Repeated delivery does not duplicate incidents");
    }

    private static void handlesRedeliveryAfterResolution() {
        Fixture fixture = new Fixture();
        InMemoryIncidentRepository repository = new InMemoryIncidentRepository();
        FailureEvent originalFailure = failure(fixture.db, 50);
        Incident resolved = Incident.open(UUID.randomUUID(), fixture.systemId, at(50), originalFailure)
                .resolve(at(70), at(60), Map.of(fixture.db, TestData.healthy(fixture.db, at(70))));
        repository.save(resolved);
        RecordingOutput output = new RecordingOutput();
        IncidentInputBoundary boundary = new IncidentInteractor(id -> Optional.of(fixture.configuration),
                (services, ids) -> Map.of(), repository, fixture.assessment(),
                new RecoveryRecommendationProvider(), CLOCK, output);
        check(boundary.processFailure(fixture.input(originalFailure)) == FailureProcessingResult.PROCESSED
                && output.processed == resolved && repository.findBySystemId(fixture.systemId).equals(List.of(resolved)),
                "A replayed failure acknowledges the original resolved incident");
        check(boundary.processFailure(fixture.input(failure(fixture.db, 95))) == FailureProcessingResult.PROCESSED
                && output.processed.getStatus() == Incident.Status.OPEN && !output.processed.getId().equals(resolved.getId())
                && repository.findBySystemId(fixture.systemId).size() == 2,
                "A new failure on the recovered service opens its own incident");
    }

    private static final class Fixture {
        private final UUID systemId = UUID.randomUUID();
        private final UUID api = UUID.randomUUID();
        private final UUID db = UUID.randomUUID();
        private final UUID web = UUID.randomUUID();
        private final UUID other = UUID.randomUUID();
        private final Dependency apiToDb = new Dependency(UUID.randomUUID(), api, db);
        private final List<Dependency> edges = List.of(apiToDb, new Dependency(UUID.randomUUID(), web, api));
        private final List<Service> services = List.of(service(api, "API"), service(db, "DB"),
                service(web, "Web"), service(other, "Other"));
        private final ConfigurationSnapshot configuration = ConfigurationSnapshot.available(
                new MonitoredSystem(systemId, "Orders", "", services, edges));

        private Service service(UUID id, String name) {
            return TestData.service(id, systemId, name, MonitoringTarget.docker(name));
        }

        private FailureInput input(FailureEvent failure) { return new FailureInput(systemId, failure, List.of()); }

        private DiagnosticSnapshot snapshot(List<FailureEvent> failures, List<HealthCheckResult> observations) {
            return new DiagnosticSnapshot(configuration, failures, observations, CLOCK.instant(), WINDOW);
        }

        private IncidentAssessment assessment() {
            return new RuleBasedIncidentAssessment(new DependencyIncidentCorrelationPolicy(), List.of(
                    new ObservedFailureRule(UUID::randomUUID), new DependencyFailureRule(UUID::randomUUID),
                    new PotentialImpactRule(UUID::randomUUID)), CLOCK, UUID::randomUUID, WINDOW);
        }
    }

    private static FailureEvent failure(UUID service, long second) {
        return TestData.failure(service, at(second));
    }

    private static HealthCheckResult result(UUID service, long second, HealthCheckResult.Outcome outcome) {
        return TestData.observation(service, at(second), outcome);
    }
}
