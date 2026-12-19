package tech.bprr.iam.session;

import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.TenantEvent;

public final class SessionEvents {

    private SessionEvents() {
    }

    /** A Keycloak authentication event mapped to a BPRR identity (identityId may be null for unknown users). */
    public record AuthenticationObserved(UUID tenantId, UUID identityId, String type, boolean success,
                                         String ipAddress, String clientId, String error, Instant occurredAt)
            implements TenantEvent {
    }

    public record DeviceRegistered(UUID tenantId, UUID identityId, UUID deviceId, String platform, String ip)
            implements TenantEvent {
    }
}
