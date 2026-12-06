package use_case.recover_service;

import entity.HealthCheckResult;
import entity.Incident;
import entity.IncidentRecoveryRecord;
import entity.RecoveryAction;
import entity.RecoveryAttempt;
import entity.Service;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import use_case.shared.ConfigurationReader;
import use_case.shared.ConfigurationSnapshot;
import use_case.monitor_service_health.ObservationStore;
import use_case.monitor_service_health.ObservationStoreException;
import use_case.shared.IncidentDataException;
import use_case.shared.IncidentRepository;

/**
 * Executes confirmed container recovery for an incident and resolves it once fresh checks verify recovery.
 * Coordinates ports only: operation choice lives in ContainerRecoveryPolicy and threshold evaluation in
 * RecoveryVerifier. Actions are re-derived from UC3's current recommendations before anything runs.
 * Observations come from UC2's ObservationStore, which monitoring keeps writing while recovery is verified;
 * UC4 only reads from it.
 */
public final class RecoveryInteractor implements RecoveryInputBoundary {
    private final IncidentRepository incidents;
    private final ConfigurationReader configurations;
    private final VerifiedRecoveryRecommendations recommendations;
    private final ContainerStateReader containerStates;
    private final ContainerOperator containers;
    private final RecoveryRecordRepository records;
    private final ObservationStore observations;
    private final ContainerRecoveryPolicy policy;
    private final RecoveryVerifier verifier;
    private final Clock clock;
    private final Supplier<UUID> attemptIds;
    private final RecoveryOutputBoundary output;
    private final Executor incidentWorker;
    private final Executor dockerWorker;
    private final Set<UUID> executing = new HashSet<>();
    private RecoveryProposal pendingPreview;

    /*
     * Fourteen parameters are kept on purpose: each is a port, policy or executor that the use case depends on
     * through an abstraction (Dependency Inversion), and the composition root (Sentinel) fills them in one place.
     * Every parameter except the two named Executors has a distinct type, so the compiler rejects most swapped
     * arguments. Grouping them into parameter objects would move the same list into another constructor without
     * adding cohesion or invariants.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public RecoveryInteractor(IncidentRepository incidents, ConfigurationReader configurations,
                              VerifiedRecoveryRecommendations recommendations, ContainerStateReader containerStates,
                              ContainerOperator containers, RecoveryRecordRepository records,
                              ObservationStore observations, ContainerRecoveryPolicy policy,
                              RecoveryVerifier verifier, Clock clock, Supplier<UUID> attemptIds,
                              RecoveryOutputBoundary output, Executor incidentWorker, Executor dockerWorker) {
        this.incidentWorker = Objects.requireNonNull(incidentWorker, "incidentWorker");
        this.dockerWorker = Objects.requireNonNull(dockerWorker, "dockerWorker");
        this.incidents = Objects.requireNonNull(incidents, "incidents");
        this.configurations = Objects.requireNonNull(configurations, "configurations");
        this.recommendations = Objects.requireNonNull(recommendations, "recommendations");
        this.containerStates = Objects.requireNonNull(containerStates, "containerStates");
        this.containers = Objects.requireNonNull(containers, "containers");
        this.records = Objects.requireNonNull(records, "records");
        this.observations = Objects.requireNonNull(observations, "observations");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.attemptIds = Objects.requireNonNull(attemptIds, "attemptIds");
        this.output = Objects.requireNonNull(output, "output");
    }

    @Override
    public CompletableFuture<Void> previewRecovery(UUID incidentId, UUID actionId) {
        return submit(() -> {
            pendingPreview = null;
            return preview(incidentId, actionId);
        });
    }

    private CompletableFuture<Void> preview(UUID incidentId, UUID actionId) {
        Optional<Target> found = findTarget(incidentId, actionId);
        if (found.isEmpty()) {
            return done();
        }
        Target target = found.get();
        return inspect(target).handleAsync((state, error) -> {
            if (error != null) {
                output.presentError("Could not inspect container " + target.containerId + ": " + cause(error).getMessage());
                output.presentManualSteps(guidance(target.incident, "Docker state is unavailable."));
            } else {
                showPreview(target, state, assessTarget(target));
            }
            return null;
        }, incidentWorker);
    }

    @Override
    public CompletableFuture<Void> executeRecovery(RecoveryRequest request) {
        return submit(() -> execute(request));
    }

    private CompletableFuture<Void> execute(RecoveryRequest request) {
        if (request.getPreview() != pendingPreview) {
            output.presentError("Confirm a current recovery preview before running a Docker operation.");
            return done();
        }
        UUID incidentId = request.getIncidentId();
        if (executing.contains(incidentId)) {
            output.presentError("Recovery is already running for this incident.");
            return done();
        }
        RecoveryProposal confirmed = pendingPreview;
        pendingPreview = null;
        Optional<Target> found = findTarget(incidentId, request.getActionId());
        if (found.isEmpty()) {
            return done();
        }
        IncidentRecoveryRecord history = records.findByIncidentId(incidentId)
                .orElse(IncidentRecoveryRecord.empty(incidentId));
        Target target = found.get();
        Instant startedAt = clock.instant();
        executing.add(incidentId);
        return inspect(target).handleAsync((state, error) -> {
            Optional<Target> current = findTarget(incidentId, request.getActionId());
            if (current.isEmpty()) {
                return done();
            }
            Target latest = current.get();
            if (!latest.containerId.equals(target.containerId)) {
                return preview(incidentId, request.getActionId());
            }
            if (error != null) {
                Throwable failure = cause(error);
                record(history, attemptIds.get(), latest, startedAt, Optional.empty(), Optional.empty(),
                        outcomeOf(failure, RecoveryAttempt.Outcome.FAILED),
                        "Could not inspect container " + latest.containerId + "; no operation was performed: "
                                + failure.getMessage());
                return done();
            }
            ServiceVerification targetHealth = assessTarget(latest);
            RecoveryDecision decision = policy.select(state, targetHealth);
            if (decision.getOperation().isEmpty()) {
                output.presentManualSteps(guidance(latest.incident, decision.getExplanation()));
                return done();
            }
            RecoveryOperation operation = decision.getOperation().orElseThrow();
            if (!matches(confirmed, latest, state, operation)) {
                showPreview(latest, state, targetHealth);
                return done();
            }
            return operate(history, latest, state, operation, startedAt);
        }, incidentWorker).thenCompose(Function.identity())
                .whenCompleteAsync((ignored, failure) -> executing.remove(incidentId), incidentWorker);
    }

    private CompletableFuture<ContainerState> inspect(Target target) {
        return CompletableFuture.supplyAsync(() -> containerStates.inspect(target.containerId), dockerWorker);
    }

    private CompletableFuture<Void> operate(IncidentRecoveryRecord history, Target target, ContainerState state,
                                            RecoveryOperation operation, Instant startedAt) {
        String identity = state.getContainerIdentity().orElseThrow();
        String description = describe(operation, identity, state);
        UUID attemptId = attemptIds.get();
        RecoveryAttempt intent = new RecoveryAttempt(attemptId, target.action.getId(), startedAt, null,
                RecoveryAttempt.Outcome.UNKNOWN, description + " was confirmed. Outcome unknown. Check the service before retrying.");
        try {
            records.save(history.recordAttempt(intent));
        } catch (IncidentDataException | IllegalArgumentException exception) {
            output.presentError("No Docker operation was sent. The confirmed attempt could not be recorded: "
                    + exception.getMessage());
            return done();
        }
        return CompletableFuture.runAsync(() -> run(operation, identity), dockerWorker)
                .handleAsync((ignored, error) -> {
                    Throwable failure = error == null ? null : cause(error);
                    RecoveryAttempt.Outcome outcome = RecoveryAttempt.Outcome.SUCCEEDED;
                    String message = description + " succeeded.";
                    if (failure != null) {
                        outcome = outcomeOf(failure, RecoveryAttempt.Outcome.UNKNOWN);
                        String result = outcome == RecoveryAttempt.Outcome.UNKNOWN ? " has an unknown outcome. " : " failed. ";
                        message = description + result + failure.getMessage();
                    }
                    // Recovery writes for this incident are excluded until this command finishes.
                    // Use the same history and ID so the atomic save replaces the intent in place.
                    boolean saved = record(history, attemptId, target, startedAt, Optional.of(state),
                            Optional.of(operation), outcome, message);
                    if (saved && failure == null) {
                        verify(target.incident.getId());
                    }
                    return null;
                }, incidentWorker);
    }

    /**
     * Runs one request on the incident worker and ends its output with exactly one presentRequestComplete, which
     * happens before the returned future completes. The worker may reject the request or, if it stops while the
     * request runs, the final step; either way the rejection is presented and the request still ends.
     */
    private CompletableFuture<Void> submit(Supplier<CompletableFuture<Void>> work) {
        CompletableFuture<Void> accepted;
        try {
            accepted = CompletableFuture.supplyAsync(work, incidentWorker).thenCompose(Function.identity());
        } catch (RuntimeException rejected) {
            endAfterRejection(rejected, new AtomicBoolean());
            return done();
        }
        AtomicBoolean ended = new AtomicBoolean();
        return accepted.<Void>handleAsync((ignored, error) -> {
            try {
                if (error != null) {
                    String message = cause(error).getMessage();
                    output.presentError(message == null ? "Recovery could not complete." : message);
                }
            } finally {
                end(ended);
            }
            return null;
        }, incidentWorker).whenComplete((ignored, failure) -> {
            // Runs on the completing thread. If the worker rejected the final step, its handler never ran.
            if (!ended.get()) {
                endAfterRejection(cause(failure), ended);
            }
        });
    }

    private void endAfterRejection(Throwable rejected, AtomicBoolean ended) {
        try {
            output.presentError("Could not complete the recovery request. " + rejected.getMessage());
        } finally {
            end(ended);
        }
    }

    private void end(AtomicBoolean ended) {
        if (ended.compareAndSet(false, true)) {
            output.presentRequestComplete();
        }
    }

    private static CompletableFuture<Void> done() {
        return CompletableFuture.completedFuture(null);
    }

    private static Throwable cause(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    private void showPreview(Target target, ContainerState state, ServiceVerification targetHealth) {
        RecoveryDecision decision = policy.select(state, targetHealth);
        if (decision.isSupported() && state.getContainerIdentity().isEmpty()) {
            output.presentManualSteps(guidance(target.incident, "Docker did not report a container identity."));
            return;
        }
        RecoveryProposal preview = new RecoveryProposal(target.action, target.service.getName(), target.containerId,
                state, targetHealth, decision, manualSteps(target.incident));
        pendingPreview = preview;
        output.presentPreview(preview);
    }

    private static boolean matches(RecoveryProposal approved, Target target, ContainerState state,
                                   RecoveryOperation operation) {
        return approved.getAction().getTargetServiceId().equals(target.service.getId())
                && approved.getContainerId().equals(target.containerId)
                && state.getContainerIdentity().isPresent()
                && approved.getState().getContainerIdentity().equals(state.getContainerIdentity())
                && approved.getDecision().getOperation().filter(operation::equals).isPresent();
    }

    @Override
    public CompletableFuture<Void> beginManualVerification(UUID incidentId) {
        return submit(() -> {
            if (availableForVerification(incidentId) && findUnresolved(incidentId).isPresent()) {
                IncidentRecoveryRecord record = records.findByIncidentId(incidentId)
                        .orElse(IncidentRecoveryRecord.empty(incidentId));
                records.save(record.beginManualVerification(clock.instant()));
                verify(incidentId);
            }
            return done();
        });
    }

    @Override
    public CompletableFuture<Void> verifyResolution(UUID incidentId) {
        return submit(() -> {
            if (availableForVerification(incidentId)) {
                verify(incidentId);
            }
            return done();
        });
    }

    @Override
    public CompletableFuture<Void> loadHistory(UUID incidentId) {
        return submit(() -> {
            output.presentHistory(records.findByIncidentId(incidentId)
                    .orElseGet(() -> IncidentRecoveryRecord.empty(incidentId)));
            return done();
        });
    }

    private boolean availableForVerification(UUID incidentId) {
        if (executing.contains(incidentId)) {
            output.presentError("Wait for the current recovery attempt to finish before verifying recovery.");
            return false;
        }
        return true;
    }

    private void verify(UUID incidentId) {
        Optional<Incident> found = findUnresolved(incidentId);
        if (found.isEmpty()) {
            return;
        }
        Incident incident = found.get();
        Optional<IncidentRecoveryRecord> record = records.findByIncidentId(incidentId);
        Optional<Instant> windowStart = record.flatMap(IncidentRecoveryRecord::getVerificationStartedAt);
        if (windowStart.isEmpty()) {
            output.presentError("No recovery is awaiting verification for this incident.");
            return;
        }
        Optional<ConfigurationSnapshot> configuration = configurations.findBySystemId(incident.getSystemId());
        if (configuration.isEmpty()) {
            output.presentError("Monitored system was not found");
            return;
        }
        Map<UUID, Service> services = configuration.get().getSystem().getServices().stream()
                .collect(Collectors.toMap(Service::getId, Function.identity()));
        Map<UUID, List<HealthCheckResult>> fresh = new HashMap<>();
        Instant now = clock.instant();
        for (UUID serviceId : incident.getRecoveryRequiredServiceIds()) {
            if (services.containsKey(serviceId)) {
                fresh.put(serviceId, history(serviceId, windowStart.get(), now));
            }
        }
        VerificationResult result = verifier.evaluate(incident, windowStart.get(), services, fresh, now);
        if (!result.isSatisfied()) {
            output.presentVerification(result);
            return;
        }
        Incident resolved;
        try {
            resolved = incident.resolve(now, windowStart.get(), result.getHealthByService());
        } catch (IllegalStateException | IllegalArgumentException exception) {
            output.presentError("Recovery could not be confirmed: " + exception.getMessage());
            return;
        }
        incidents.save(resolved);
        output.presentResolved(new ResolutionResult(resolved, record.get().getAttempts(), result));
    }

    /** The target's health from checks since its latest recorded failure; decides whether a restart is warranted. */
    private ServiceVerification assessTarget(Target target) {
        return recommendations.assess(target.incident, target.service, clock.instant());
    }

    /**
     * Reads only the verification window. RecoveryVerifier also excludes checks before later incident failures.
     * Storage failures become IncidentDataException, like other data access.
     */
    private List<HealthCheckResult> history(UUID serviceId, Instant earliest, Instant latest) {
        try {
            return earliest.isAfter(latest) ? List.of()
                    : observations.findByServiceIdBetween(serviceId, earliest, latest);
        } catch (ObservationStoreException exception) {
            throw new IncidentDataException("Observations could not be read: " + exception.getMessage(), exception);
        }
    }

    /** Saves the attempt and presents it. Returns false if the attempt could not be saved. */
    private boolean record(IncidentRecoveryRecord history, UUID attemptId, Target target, Instant startedAt,
                           Optional<ContainerState> state, Optional<RecoveryOperation> operation,
                           RecoveryAttempt.Outcome outcome, String message) {
        Instant completedAt = clock.instant();
        if (completedAt.isBefore(startedAt)) {
            completedAt = startedAt;
        }
        RecoveryAttempt attempt = new RecoveryAttempt(attemptId, target.action.getId(), startedAt,
                completedAt, outcome, message);
        try {
            records.save(history.recordAttempt(attempt));
        } catch (IncidentDataException | IllegalArgumentException exception) {
            output.presentError("The recovery attempt (" + outcome + ": " + message
                    + ") could not be recorded: " + exception.getMessage());
            return false;
        }
        output.presentAttempt(new RecoveryAttemptResult(target.action, target.containerId, state, operation, attempt));
        return true;
    }

    /** Validates that the action is currently recommended for an unresolved incident and targets a container. */
    private Optional<Target> findTarget(UUID incidentId, UUID actionId) {
        Optional<Incident> found = findUnresolved(incidentId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Incident incident = found.get();
        Optional<ConfigurationSnapshot> configuration = configurations.findBySystemId(incident.getSystemId());
        if (configuration.isEmpty()) {
            output.presentError("Monitored system was not found");
            return Optional.empty();
        }
        List<RecoveryAction> recommended = recommendations.recommend(incident, configuration.get());
        Optional<RecoveryAction> action = recommended.stream()
                .filter(candidate -> candidate.getId().equals(actionId)).findFirst();
        if (action.isEmpty()) {
            if (recommended.isEmpty()) {
                output.presentManualSteps(guidance(incident,
                        "No supported recovery action is available for this incident."));
            } else {
                output.presentError("The selected recovery action is no longer recommended for this incident.");
            }
            return Optional.empty();
        }
        // RecoveryRecommendationProvider recommends only configured Docker services, which always have a container ID.
        // If that contract broke, submit() would present the message below and end the request.
        UUID targetId = action.get().getTargetServiceId();
        Service service = configuration.get().getSystem().getServices().stream()
                .filter(candidate -> candidate.getId().equals(targetId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Recommended recovery target " + targetId + " is not a configured service."));
        String containerId = service.getMonitoringTarget().getContainerId()
                .orElseThrow(() -> new IllegalStateException("Recommended recovery target " + service.getName() + " has no Docker container ID."));
        return Optional.of(new Target(incident, action.get(), service, containerId));
    }

    private Optional<Incident> findUnresolved(UUID incidentId) {
        Optional<Incident> incident = incidents.findById(incidentId);
        if (incident.isEmpty()) {
            output.presentError("Incident was not found");
            return Optional.empty();
        }
        if (incident.get().getStatus() == Incident.Status.RESOLVED) {
            output.presentError("The incident is already resolved");
            return Optional.empty();
        }
        return incident;
    }

    private void run(RecoveryOperation operation, String containerId) {
        switch (operation) {
            case START:
                containers.start(containerId);
                break;
            case UNPAUSE:
                containers.unpause(containerId);
                break;
            case RESTART:
                containers.restart(containerId);
                break;
            default:
                throw new IllegalStateException("Unsupported operation " + operation);
        }
    }

    private static RecoveryAttempt.Outcome outcomeOf(Throwable exception, RecoveryAttempt.Outcome unexpected) {
        if (!(exception instanceof ContainerOperationException)) {
            return unexpected;
        }
        switch (((ContainerOperationException) exception).getKind()) {
            case UNKNOWN_OUTCOME:
                return RecoveryAttempt.Outcome.UNKNOWN;
            case PERMISSION_DENIED:
                return RecoveryAttempt.Outcome.PERMISSION_DENIED;
            default:
                return RecoveryAttempt.Outcome.FAILED;
        }
    }

    private static String describe(RecoveryOperation operation, String containerId, ContainerState state) {
        return operation + " of container " + containerId + " (was " + state + ")";
    }

    private static ManualRecoveryGuidance guidance(Incident incident, String reason) {
        return new ManualRecoveryGuidance(incident.getId(), reason, manualSteps(incident));
    }

    /** Distinct next steps from the incident's active findings, in finding order. */
    private static List<String> manualSteps(Incident incident) {
        Set<String> steps = new LinkedHashSet<>();
        incident.getActiveFindings().forEach(finding -> steps.addAll(finding.getNextSteps()));
        return List.copyOf(steps);
    }

    private static final class Target {
        private final Incident incident;
        private final RecoveryAction action;
        private final Service service;
        private final String containerId;

        private Target(Incident incident, RecoveryAction action, Service service, String containerId) {
            this.incident = incident;
            this.action = action;
            this.service = service;
            this.containerId = containerId;
        }
    }
}
