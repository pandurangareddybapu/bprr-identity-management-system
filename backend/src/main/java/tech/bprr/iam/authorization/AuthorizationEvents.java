package tech.bprr.iam.authorization;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.shared.TenantEvent;

public final class AuthorizationEvents {

    private AuthorizationEvents() {
    }

    @Externalized("bprr.iam.authorization::#{tenantId()}")
    public record RoleAssigned(UUID tenantId, UUID assignmentId, UUID identityId, UUID roleId,
                               Set<UUID> entitlementIds, Instant validUntil, AssignmentSource source,
                               boolean privileged) implements TenantEvent {
    }

    @Externalized("bprr.iam.authorization::#{tenantId()}")
    public record RoleRevoked(UUID tenantId, UUID assignmentId, UUID identityId, UUID roleId,
                              Set<UUID> entitlementIds, String reason) implements TenantEvent {
    }

    /** Role definition changed (permissions/entitlements/hierarchy): cached access must be recomputed. */
    public record RoleDefinitionChanged(UUID tenantId, UUID roleId, Set<UUID> addedEntitlements,
                                        Set<UUID> removedEntitlements) implements TenantEvent {
    }
}
