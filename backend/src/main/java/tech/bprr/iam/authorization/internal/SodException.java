package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Time-bound, approved mitigation allowing a specific identity to hold a conflicting role pair. */
@Entity
@Table(schema = "authz", name = "sod_exception")
public class SodException extends TenantScopedEntity {

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "rule_id", nullable = false)
    private UUID ruleId;
    @Column(nullable = false)
    private String justification;
    @Column(name = "approved_by", nullable = false)
    private UUID approvedBy;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected SodException() {
    }

    SodException(UUID identityId, UUID ruleId, String justification, UUID approvedBy, Instant expiresAt) {
        this.identityId = identityId;
        this.ruleId = ruleId;
        this.justification = justification;
        this.approvedBy = approvedBy;
        this.expiresAt = expiresAt;
    }

    public UUID getIdentityId() { return identityId; }
    public UUID getRuleId() { return ruleId; }
    public String getJustification() { return justification; }
    public UUID getApprovedBy() { return approvedBy; }
    public Instant getExpiresAt() { return expiresAt; }
}
