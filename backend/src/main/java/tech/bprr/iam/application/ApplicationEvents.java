package tech.bprr.iam.application;

import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.shared.TenantEvent;

public final class ApplicationEvents {

    private ApplicationEvents() {
    }

    @Externalized("bprr.iam.application::#{tenantId()}")
    public record ApplicationDecommissioned(UUID tenantId, UUID applicationId) implements TenantEvent {
    }

    public record ClientSecretRotationDue(UUID tenantId, UUID applicationId, UUID ownerIdentityId, String clientId,
                                         long ageDays) implements TenantEvent {
    }

    public record EntitlementDeactivated(UUID tenantId, UUID applicationId, UUID entitlementId)
            implements TenantEvent {
    }
}
