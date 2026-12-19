package tech.bprr.iam.workflow.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Out-of-office approval delegation for a bounded period. */
@Entity
@Table(schema = "workflow", name = "delegation")
public class Delegation extends TenantScopedEntity {

    @Column(name = "delegator_id", nullable = false)
    private UUID delegatorId;
    @Column(name = "delegate_id", nullable = false)
    private UUID delegateId;
    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;
    @Column(name = "valid_until", nullable = false)
    private Instant validUntil;
    private String reason;
    private boolean revoked;

    protected Delegation() {
    }

    Delegation(UUID delegatorId, UUID delegateId, Instant validFrom, Instant validUntil, String reason) {
        this.delegatorId = delegatorId;
        this.delegateId = delegateId;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.reason = reason;
    }

    boolean activeAt(Instant t) {
        return !revoked && !validFrom.isAfter(t) && validUntil.isAfter(t);
    }

    void revoke() { revoked = true; }

    public UUID getDelegatorId() { return delegatorId; }
    public UUID getDelegateId() { return delegateId; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidUntil() { return validUntil; }
    public String getReason() { return reason; }
    public boolean isRevoked() { return revoked; }
}
