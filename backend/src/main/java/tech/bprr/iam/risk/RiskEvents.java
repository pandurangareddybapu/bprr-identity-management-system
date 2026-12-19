package tech.bprr.iam.risk;

import java.util.UUID;
import tech.bprr.iam.shared.TenantEvent;

public final class RiskEvents {

    private RiskEvents() {
    }

    public record RiskAlertRaised(UUID tenantId, UUID alertId, UUID identityId, String severity, String title)
            implements TenantEvent {
    }

    /** Recorded by other modules (e.g. privileged access) as an explainable risk signal. */
    public record RiskSignalReported(UUID tenantId, UUID identityId, String type, int weight, String detail)
            implements TenantEvent {
    }
}
