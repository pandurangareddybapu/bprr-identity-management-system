package tech.bprr.iam.session.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Registered device. Only a hash of the client-held device key is stored. */
@Entity
@Table(schema = "session", name = "device")
public class Device extends TenantScopedEntity {

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "device_key_hash", nullable = false)
    private String deviceKeyHash;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String platform;
    @Column(name = "user_agent")
    private String userAgent;
    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;
    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;
    @Column(name = "last_ip")
    private String lastIp;
    private boolean trusted;
    @Column(name = "trusted_at")
    private Instant trustedAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected Device() {
    }

    Device(UUID identityId, String deviceKeyHash, String name, String platform, String userAgent, String ip) {
        this.identityId = identityId;
        this.deviceKeyHash = deviceKeyHash;
        this.name = name;
        this.platform = platform;
        this.userAgent = userAgent;
        this.firstSeenAt = Instant.now();
        this.lastSeenAt = firstSeenAt;
        this.lastIp = ip;
    }

    void seen(String ip, String userAgent) {
        lastSeenAt = Instant.now();
        lastIp = ip;
        if (userAgent != null) {
            this.userAgent = userAgent;
        }
    }

    void trust() {
        trusted = true;
        trustedAt = Instant.now();
    }

    void revoke() {
        trusted = false;
        revokedAt = Instant.now();
    }

    boolean active() { return revokedAt == null; }

    public UUID getIdentityId() { return identityId; }
    public String getDeviceKeyHash() { return deviceKeyHash; }
    public String getName() { return name; }
    public String getPlatform() { return platform; }
    public String getUserAgent() { return userAgent; }
    public Instant getFirstSeenAt() { return firstSeenAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public String getLastIp() { return lastIp; }
    public boolean isTrusted() { return trusted; }
    public Instant getTrustedAt() { return trustedAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
