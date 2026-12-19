package tech.bprr.iam.session.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakModels.UserSession;
import tech.bprr.iam.session.SessionEvents.DeviceRegistered;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;
import tech.bprr.iam.shared.web.RequestMetadata;

@Service
@Transactional
public class SessionService {

    public record SessionView(String id, String ipAddress, Instant started, Instant lastAccess,
                              List<String> clients) {
    }

    private final KeycloakAdminClient keycloak;
    private final IdentityDirectory identities;
    private final TenantRegistry tenants;
    private final DeviceRepository devices;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    SessionService(KeycloakAdminClient keycloak, IdentityDirectory identities, TenantRegistry tenants,
                   DeviceRepository devices, AuditLog audit, ApplicationEventPublisher events) {
        this.keycloak = keycloak;
        this.identities = identities;
        this.tenants = tenants;
        this.devices = devices;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ sessions (Keycloak authoritative)

    @Transactional(readOnly = true)
    public List<SessionView> sessions(UUID identityId) {
        String subject = subject(identityId);
        if (subject == null) {
            return List.of();
        }
        return keycloak.userSessions(realm(), subject).stream()
                .sorted(Comparator.comparing(UserSession::lastAccess, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(s -> new SessionView(s.id(), s.ipAddress(), s.start() == null ? null : Instant.ofEpochMilli(s.start()),
                        s.lastAccess() == null ? null : Instant.ofEpochMilli(s.lastAccess()),
                        s.clients() == null ? List.of() : List.copyOf(s.clients().values()))).toList();
    }

    public void revokeSession(UUID identityId, String sessionId) {
        String subject = subject(identityId);
        boolean owned = subject != null && keycloak.userSessions(realm(), subject).stream()
                .anyMatch(s -> s.id().equals(sessionId));
        if (!owned) {
            throw ApiException.notFound("Session", sessionId);
        }
        keycloak.deleteSession(realm(), sessionId);
        audit.record(AuditEntry.of("session.revoked", "session", sessionId).subject(identityId).build());
    }

    public void revokeAll(UUID identityId, String reason) {
        String subject = subject(identityId);
        if (subject == null) {
            return;
        }
        keycloak.logoutUser(realm(), subject);
        audit.record(AuditEntry.of("session.all_revoked", "identity", identityId).subject(identityId).reason(reason)
                .build());
    }

    /** Enforces the tenant's concurrent-session limit by ending the oldest sessions. */
    public int enforceConcurrentLimit(UUID identityId) {
        int max = tenants.require(TenantContext.require()).policy().maxConcurrentSessions();
        String subject = subject(identityId);
        if (subject == null) {
            return 0;
        }
        List<UserSession> active = keycloak.userSessions(realm(), subject).stream()
                .sorted(Comparator.comparing(UserSession::start, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        int excess = active.size() - max;
        for (int i = 0; i < excess; i++) {
            keycloak.deleteSession(realm(), active.get(i).id());
        }
        if (excess > 0) {
            audit.record(AuditEntry.of("session.concurrent_limit_enforced", "identity", identityId)
                    .subject(identityId).detail("ended", excess).detail("limit", max).build());
        }
        return Math.max(0, excess);
    }

    // ------------------------------------------------------------------ devices

    @Transactional(readOnly = true)
    public List<Device> devices(UUID identityId) {
        return devices.findByIdentityIdOrderByLastSeenAtDesc(identityId);
    }

    /** Registers (or refreshes) a device for the calling identity. The raw device key never leaves the client. */
    public Device register(String deviceKey, String name, String platform) {
        UUID me = Actors.requireIdentity();
        if (deviceKey == null || deviceKey.length() < 32 || deviceKey.length() > 512) {
            throw ApiException.badRequest("invalid_device_key", "Device key must be 32-512 characters");
        }
        String hash = sha256(deviceKey);
        RequestMetadata.Data req = RequestMetadata.current().orElse(null);
        String ip = req == null ? null : req.clientIp();
        String ua = req == null ? null : req.userAgent();
        return devices.findByIdentityIdAndDeviceKeyHash(me, hash).map(d -> {
            if (!d.active()) {
                throw ApiException.rule("device_revoked", "This device was revoked; register a new device key");
            }
            d.seen(ip, ua);
            return d;
        }).orElseGet(() -> {
            Device d = devices.save(new Device(me, hash, name, platform, ua, ip));
            audit.record(AuditEntry.of("device.registered", "device", d.getId()).subject(me)
                    .detail("platform", platform).detail("name", name).build());
            events.publishEvent(new DeviceRegistered(TenantContext.require(), me, d.getId(), platform, ip));
            return d;
        });
    }

    public Device trust(UUID identityId, UUID deviceId) {
        if (!Actors.require().strongAuthentication()) {
            throw ApiException.forbidden("Trusting a device requires multi-factor authentication in this session");
        }
        Device d = load(identityId, deviceId);
        if (!d.active()) {
            throw ApiException.rule("device_revoked", "Device is revoked");
        }
        d.trust();
        audit.record(AuditEntry.of("device.trusted", "device", deviceId).subject(identityId).build());
        return d;
    }

    public Device revokeDevice(UUID identityId, UUID deviceId) {
        Device d = load(identityId, deviceId);
        d.revoke();
        audit.record(AuditEntry.of("device.revoked", "device", deviceId).subject(identityId).build());
        return d;
    }

    // ------------------------------------------------------------------ helpers

    private Device load(UUID identityId, UUID deviceId) {
        return devices.findById(deviceId).filter(d -> d.getIdentityId().equals(identityId))
                .orElseThrow(() -> ApiException.notFound("Device", deviceId));
    }

    private String subject(UUID identityId) {
        IdentitySummary i = identities.require(identityId);
        return i.externalSubject();
    }

    private String realm() {
        return tenants.require(TenantContext.require()).realm();
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    Map<String, Object> deviceSummary(Device d) {
        return Map.of("id", d.getId(), "platform", d.getPlatform());
    }
}
