package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** IdentityRole: an identity holds a role for a validity window, from a recorded source. */
@Entity
@Table(schema = "authz", name = "role_assignment")
public class RoleAssignment extends TenantScopedEntity {

    public enum Status { ACTIVE, EXPIRED, REVOKED }

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;
    @Column(name = "valid_until")
    private Instant validUntil;
    @Enumerated(EnumType.STRING)
    @Column(name = "assignment_source", nullable = false)
    private AssignmentSource source;
    @Column(name = "source_ref")
    private String sourceRef;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;
    @Column(name = "scope_org_unit_id")
    private UUID scopeOrgUnitId;
    private String justification;
    @Column(name = "granted_by", nullable = false)
    private UUID grantedBy;
    @Column(name = "revoked_at")
    private Instant revokedAt;
    @Column(name = "revoked_by")
    private UUID revokedBy;
    @Column(name = "revoke_reason")
    private String revokeReason;

    protected RoleAssignment() {
    }

    RoleAssignment(UUID identityId, UUID roleId, Instant validFrom, Instant validUntil, AssignmentSource source,
                   String sourceRef, UUID scopeOrgUnitId, String justification, UUID grantedBy) {
        this.identityId = identityId;
        this.roleId = roleId;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.source = source;
        this.sourceRef = sourceRef;
        this.scopeOrgUnitId = scopeOrgUnitId;
        this.justification = justification;
        this.grantedBy = grantedBy;
    }

    boolean effectiveAt(Instant at) {
        return status == Status.ACTIVE && !validFrom.isAfter(at) && (validUntil == null || validUntil.isAfter(at));
    }

    void extendTo(Instant until) {
        if (validUntil != null && (until == null || until.isAfter(validUntil))) {
            validUntil = until;
        }
    }

    void revoke(UUID by, String reason) {
        status = Status.REVOKED;
        revokedAt = Instant.now();
        revokedBy = by;
        revokeReason = reason;
    }

    void expire() {
        status = Status.EXPIRED;
        revokedAt = Instant.now();
        revokeReason = "validity ended";
    }

    void moveTo(UUID identityId) {
        this.identityId = identityId;
    }

    public UUID getIdentityId() { return identityId; }
    public UUID getRoleId() { return roleId; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidUntil() { return validUntil; }
    public AssignmentSource getSource() { return source; }
    public String getSourceRef() { return sourceRef; }
    public Status getStatus() { return status; }
    public UUID getScopeOrgUnitId() { return scopeOrgUnitId; }
    public String getJustification() { return justification; }
    public UUID getGrantedBy() { return grantedBy; }
    public Instant getRevokedAt() { return revokedAt; }
    public UUID getRevokedBy() { return revokedBy; }
    public String getRevokeReason() { return revokeReason; }
}
