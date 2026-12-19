package tech.bprr.iam.privileged.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "privileged", name = "ssh_key")
public class SshKey extends TenantScopedEntity {

    public enum Status { ACTIVE, REVOKED, EXPIRED }

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(nullable = false)
    private String fingerprint;
    @Column(name = "key_type", nullable = false)
    private String keyType;
    @Column(name = "key_bits", nullable = false)
    private int keyBits;
    @Column(name = "public_key", nullable = false)
    private String publicKey;
    private String comment;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;
    @Column(name = "revoked_reason")
    private String revokedReason;
    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    protected SshKey() {
    }

    SshKey(UUID identityId, SshKeys.Parsed parsed, String comment, Instant expiresAt) {
        this.identityId = identityId;
        this.fingerprint = parsed.fingerprint();
        this.keyType = parsed.type();
        this.keyBits = parsed.bits();
        this.publicKey = parsed.normalized();
        this.comment = comment;
        this.expiresAt = expiresAt;
    }

    void revoke(String reason) {
        status = Status.REVOKED;
        revokedReason = reason;
    }

    void expire() { status = Status.EXPIRED; }

    boolean usable() { return status == Status.ACTIVE && expiresAt.isAfter(Instant.now()); }

    public UUID getIdentityId() { return identityId; }
    public String getFingerprint() { return fingerprint; }
    public String getKeyType() { return keyType; }
    public int getKeyBits() { return keyBits; }
    public String getPublicKey() { return publicKey; }
    public String getComment() { return comment; }
    public Instant getExpiresAt() { return expiresAt; }
    public Status getStatus() { return status; }
    public String getRevokedReason() { return revokedReason; }
    public Instant getLastUsedAt() { return lastUsedAt; }
}
