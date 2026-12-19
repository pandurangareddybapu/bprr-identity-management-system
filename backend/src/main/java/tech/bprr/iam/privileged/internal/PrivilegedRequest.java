package tech.bprr.iam.privileged.internal;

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
@Table(schema = "privileged", name = "access_request")
public class PrivilegedRequest extends TenantScopedEntity {

    public enum Status { PENDING_APPROVAL, ACTIVE, EXPIRED, REJECTED, CANCELLED, REVOKED }
    public enum PostReview { PENDING, ACCEPTED, FLAGGED }

    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(nullable = false)
    private String justification;
    @Column(name = "ticket_ref")
    private String ticketRef;
    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;
    private boolean emergency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING_APPROVAL;
    @Column(name = "approval_process_id")
    private UUID approvalProcessId;
    @Column(name = "assignment_id")
    private UUID assignmentId;
    @Column(name = "activated_at")
    private Instant activatedAt;
    @Column(name = "expires_at")
    private Instant expiresAt;
    @Enumerated(EnumType.STRING)
    @Column(name = "post_review_status")
    private PostReview postReviewStatus;
    @Column(name = "post_reviewed_by")
    private UUID postReviewedBy;
    @Column(name = "post_review_comment")
    private String postReviewComment;

    protected PrivilegedRequest() {
    }

    PrivilegedRequest(UUID requesterId, UUID roleId, String justification, String ticketRef, int durationMinutes,
                      boolean emergency) {
        this.requesterId = requesterId;
        this.roleId = roleId;
        this.justification = justification;
        this.ticketRef = ticketRef;
        this.durationMinutes = durationMinutes;
        this.emergency = emergency;
        if (emergency) {
            this.postReviewStatus = PostReview.PENDING;
        }
    }

    void awaitApproval(UUID processId) { this.approvalProcessId = processId; }

    void activate(UUID assignmentId, Instant expiresAt) {
        this.status = Status.ACTIVE;
        this.assignmentId = assignmentId;
        this.activatedAt = Instant.now();
        this.expiresAt = expiresAt;
    }

    void close(Status s) {
        if (status == Status.EXPIRED || status == Status.REVOKED || status == Status.REJECTED
                || status == Status.CANCELLED) {
            return;
        }
        status = s;
    }

    void postReview(PostReview result, UUID by, String comment) {
        if (postReviewStatus != PostReview.PENDING) {
            throw ApiException.rule("no_review_due", "No post-review is pending for this request");
        }
        postReviewStatus = result;
        postReviewedBy = by;
        postReviewComment = comment;
    }

    public UUID getRequesterId() { return requesterId; }
    public UUID getRoleId() { return roleId; }
    public String getJustification() { return justification; }
    public String getTicketRef() { return ticketRef; }
    public int getDurationMinutes() { return durationMinutes; }
    public boolean isEmergency() { return emergency; }
    public Status getStatus() { return status; }
    public UUID getApprovalProcessId() { return approvalProcessId; }
    public UUID getAssignmentId() { return assignmentId; }
    public Instant getActivatedAt() { return activatedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public PostReview getPostReviewStatus() { return postReviewStatus; }
    public UUID getPostReviewedBy() { return postReviewedBy; }
    public String getPostReviewComment() { return postReviewComment; }
}
