package tech.bprr.iam.identity;

import java.util.Set;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.shared.TenantEvent;

/** Domain events published by the identity registry (also externalised to Kafka for other BPRR products). */
public final class IdentityEvents {

    private IdentityEvents() {
    }

    @Externalized("bprr.iam.identity::#{tenantId()}")
    public record IdentityCreated(UUID tenantId, UUID identityId, IdentityType type, String username,
                                  LifecycleStatus status) implements TenantEvent {
    }

    @Externalized("bprr.iam.identity::#{tenantId()}")
    public record IdentityUpdated(UUID tenantId, UUID identityId, Set<String> changedFields) implements TenantEvent {
    }

    @Externalized("bprr.iam.identity::#{tenantId()}")
    public record IdentityStatusChanged(UUID tenantId, UUID identityId, LifecycleStatus from, LifecycleStatus to,
                                        String reason) implements TenantEvent {
    }

    @Externalized("bprr.iam.identity::#{tenantId()}")
    public record IdentityMerged(UUID tenantId, UUID survivorId, UUID mergedId) implements TenantEvent {
    }
}
