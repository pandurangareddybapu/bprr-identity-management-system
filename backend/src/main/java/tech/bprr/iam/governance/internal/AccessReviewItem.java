package tech.bprr.iam.governance.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "governance", name = "access_review_item")
public class AccessReviewItem extends TenantScopedEntity {

    public enum Decision { PENDING, CERTIFY, REVOKE, NOT_REVIEWED_REVOKED, NOT_REVIEWED_KEPT, NO_LONGER_ASSIGNED }

    @Column(name = "review_id", nullable = false)
    private UUID reviewId;
    @Column(name = "assignment_id", nullable = false)
    private UUID assignmentId;
    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(name = "role_name", nullable = false)
    private String roleName;
    private boolean privileged;
    @Column(name = "reviewer_id", nullable = false)
    private UUID reviewerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Decision decision = Decision.PENDING;
    private String comment;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "decided_by")
    private UUID decidedBy;

    protected AccessReviewItem() {
    }

    AccessReviewItem(UUID reviewId, UUID assignmentId, UUID identityId, UUID roleId, String roleName,
                     boolean privileged, UUID reviewerId) {
        this.reviewId = reviewId;
        this.assignmentId = assignmentId;
        this.identityId = identityId;
        this.roleId = roleId;
        this.roleName = roleName;
        this.privileged = privileged;
        this.reviewerId = reviewerId;
    }

    void decide(Decision d, String comment, UUID by) {
        if (decision != Decision.PENDING) {
            throw ApiException.rule("already_decided", "Item was already decided");
        }
        this.decision = d;
        this.comment = comment;
        this.decidedAt = Instant.now();
        this.decidedBy = by;
    }

    public UUID getReviewId() { return reviewId; }
    public UUID getAssignmentId() { return assignmentId; }
    public UUID getIdentityId() { return identityId; }
    public UUID getRoleId() { return roleId; }
    public String getRoleName() { return roleName; }
    public boolean isPrivileged() { return privileged; }
    public UUID getReviewerId() { return reviewerId; }
    public Decision getDecision() { return decision; }
    public String getComment() { return comment; }
    public Instant getDecidedAt() { return decidedAt; }
    public UUID getDecidedBy() { return decidedBy; }
}
