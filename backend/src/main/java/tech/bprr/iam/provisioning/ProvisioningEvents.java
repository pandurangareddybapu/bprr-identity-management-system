package tech.bprr.iam.provisioning;

import java.util.UUID;
import tech.bprr.iam.shared.TenantEvent;

public final class ProvisioningEvents {

    private ProvisioningEvents() {
    }

    /** A target-system account with no (or a terminated) BPRR identity was found during reconciliation. */
    public record OrphanAccountDetected(UUID tenantId, UUID connectorId, String connectorName,
                                        String externalAccountId, String reason) implements TenantEvent {
    }

    public record ProvisioningJobFailed(UUID tenantId, UUID jobId, UUID connectorId, UUID identityId,
                                        String error, boolean dead) implements TenantEvent {
    }
}
