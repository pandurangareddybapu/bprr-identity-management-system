package tech.bprr.iam.privileged;

import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.TenantEvent;

public final class PrivilegedEvents {

    private PrivilegedEvents() {
    }

    public record ElevationActivated(UUID tenantId, UUID requestId, UUID identityId, UUID roleId, boolean emergency,
                                     Instant expiresAt) implements TenantEvent {
    }
}
