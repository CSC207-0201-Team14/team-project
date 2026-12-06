package use_case.recover_service;

import entity.FailureEvent;
import entity.HealthCheckResult;
import entity.Incident;
import entity.RecoveryAction;
import entity.RecoveryAttempt;
import entity.ServiceHealth;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/** Run explicitly after mvn test-compile, following the existing test convention. */
public final class RecoveryValueChecks {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final UUID INCIDENT = UUID.randomUUID();
    private static final UUID SERVICE = UUID.randomUUID();
    private static final RecoveryAction ACTION = new RecoveryAction(UUID.randomUUID(), INCIDENT, SERVICE,
            RecoveryAction.ActionType.RECOVER_DOCKER_CONTAINER, "Recover container db");

    public static void main(String[] args) {
        attemptResultRequiresTheActionsAttempt();
        decisionRequiresAnExplanation();
        proposalRequiresTheTargetsHealth();
        requestRequiresAnExecutableProposal();
        resolutionRequiresAResolvedIncident();
        serviceVerificationDescribesItsOwnService();
        verificationStatusMatchesItsServices();
        System.out.println("UC4 recovery value checks passed");
    }

    private static void attemptResultRequiresTheActionsAttempt() {
        RecoveryAttempt other = new RecoveryAttempt(UUID.randomUUID(), UUID.randomUUID(), START, START,
                RecoveryAttempt.Outcome.SUCCEEDED, "started");
        rejects(() -> new RecoveryAttemptResult(ACTION, "db", Optional.empty(), Optional.empty(),
                other));
    }

    private static void decisionRequiresAnExplanation() {
        rejects(() -> RecoveryDecision.unsuitable("  "));
    }

    private static void proposalRequiresTheTargetsHealth() {
        ServiceVerification otherService = verification(UUID.randomUUID());
        rejects(() -> new RecoveryProposal(ACTION, "DB", "db", running(), otherService,
                RecoveryDecision.perform(RecoveryOperation.RESTART, "Restart it."), List.of()));
    }

    private static void requestRequiresAnExecutableProposal() {
        RecoveryProposal manual = new RecoveryProposal(ACTION, "DB", "db", running(), verification(SERVICE),
                RecoveryDecision.unsuitable("The container is restarting."), List.of("Check the logs"));
        rejects(() -> new RecoveryRequest(manual));
    }

    private static void resolutionRequiresAResolvedIncident() {
        HealthCheckResult failed = new HealthCheckResult(UUID.randomUUID(), SERVICE, START,
                HealthCheckResult.Outcome.FAIL, OptionalLong.empty(), "down");
        Incident open = Incident.open(INCIDENT, UUID.randomUUID(), START,
                new FailureEvent(UUID.randomUUID(), SERVICE, START, List.of(failed)));
        VerificationResult satisfied = new VerificationResult(INCIDENT, START, VerificationResult.Status.SATISFIED,
                List.of());
        rejects(() -> new ResolutionResult(open, List.of(), satisfied));
    }

    private static void serviceVerificationDescribesItsOwnService() {
        ServiceHealth otherHealth = ServiceHealth.unobserved(UUID.randomUUID());
        rejects(() -> new ServiceVerification(SERVICE, "DB", otherHealth, 0, 3, "No checks yet"));
        rejects(() -> new ServiceVerification(SERVICE, "DB", ServiceHealth.unobserved(SERVICE), -1, 3,
                "No checks yet"));
        rejects(() -> new ServiceVerification(SERVICE, "DB", ServiceHealth.unobserved(SERVICE), 0, -1,
                "No checks yet"));
    }

    private static void verificationStatusMatchesItsServices() {
        rejects(() -> new VerificationResult(INCIDENT, START, VerificationResult.Status.PENDING, List.of()));
        rejects(() -> new VerificationResult(INCIDENT, START, VerificationResult.Status.SATISFIED,
                List.of(verification(SERVICE))));
    }

    private static ContainerState running() {
        return new ContainerState(ContainerState.Status.RUNNING, false, "db-id");
    }

    private static ServiceVerification verification(UUID serviceId) {
        return new ServiceVerification(serviceId, "DB", ServiceHealth.unobserved(serviceId), 0, 3, "No checks yet");
    }

    private static void rejects(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }
}
