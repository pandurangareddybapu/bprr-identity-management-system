package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Standing eligibility to self-activate a role just in time for a bounded duration. */
@Entity
@Table(schema = "authz", name = "jit_eligibility")
public class JitEligibility extends TenantScopedEntity {

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(name = "max_duration_minutes", nullable = false)
    private int maxDurationMinutes;
    @Column(name = "valid_until")
    private Instant validUntil;

    protected JitEligibility() {
    }

    JitEligibility(UUID identityId, UUID roleId, int maxDurationMinutes, Instant validUntil) {
        this.identityId = identityId;
        this.roleId = roleId;
        this.maxDurationMinutes = maxDurationMinutes;
        this.validUntil = validUntil;
    }

    boolean usable() {
        return validUntil == null || validUntil.isAfter(Instant.now());
    }

    public UUID getIdentityId() { return identityId; }
    public UUID getRoleId() { return roleId; }
    public int getMaxDurationMinutes() { return maxDurationMinutes; }
    public Instant getValidUntil() { return validUntil; }
}
