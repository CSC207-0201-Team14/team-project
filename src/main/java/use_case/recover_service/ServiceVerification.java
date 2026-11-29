package use_case.recover_service;

import entity.HealthStatus;
import entity.ServiceHealth;
import java.util.Objects;
import java.util.UUID;

/**
 * One service's recovery progress against its recovery threshold, evaluated by RecoveryVerifier over a window:
 * since verification started (resolution), or since the service's latest recorded failure (restart guard).
 */
public final class ServiceVerification {
    private final UUID serviceId;
    private final String serviceName;
    private final ServiceHealth health;
    private final int consecutivePasses;
    private final int requiredPasses;
    private final String explanation;

    public ServiceVerification(UUID serviceId, String serviceName, ServiceHealth health, int consecutivePasses, int requiredPasses,
                               String explanation) {
        this.serviceId = Objects.requireNonNull(serviceId, "serviceId");
        this.serviceName = Objects.requireNonNull(serviceName, "serviceName");
        this.health = Objects.requireNonNull(health, "health");
        this.consecutivePasses = consecutivePasses;
        this.requiredPasses = requiredPasses;
        this.explanation = Objects.requireNonNull(explanation, "explanation");
        if (!serviceId.equals(health.getServiceId()) || consecutivePasses < 0 || requiredPasses < 0) {
            throw new IllegalArgumentException("Verification progress must describe its own service");
        }
    }

    public String getServiceName() { return serviceName; }
    public UUID getServiceId() { return serviceId; }
    /** Health evaluated only from checks recorded inside the evaluation window. */
    public ServiceHealth getHealth() { return health; }
    public int getConsecutivePasses() { return consecutivePasses; }
    /** The service's configured recovery threshold, or 0 when the service is no longer configured. */
    public int getRequiredPasses() { return requiredPasses; }
    public String getExplanation() { return explanation; }

    public boolean isVerified() {
        return health.getStatus() == HealthStatus.HEALTHY;
    }
}
