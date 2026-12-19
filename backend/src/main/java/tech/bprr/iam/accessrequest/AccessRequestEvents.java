package tech.bprr.iam.accessrequest;

import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.shared.TenantEvent;

public final class AccessRequestEvents {

    private AccessRequestEvents() {
    }

    @Externalized("bprr.iam.access-request::#{tenantId()}")
    public record AccessRequestDecided(UUID tenantId, UUID requestId, UUID requesterId, UUID subjectIdentityId,
                                       String status, String comment) implements TenantEvent {
    }
}
