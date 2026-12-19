package tech.bprr.iam.workflow.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "workflow", name = "approval_process")
public class ApprovalProcess extends TenantScopedEntity {

    public enum Status { PENDING, APPROVED, REJECTED, CANCELLED, EXPIRED }

    @Column(name = "subject_type", nullable = false)
    private String subjectType;
    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;
    @Column(nullable = false)
    private String title;
    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;
    @Column(name = "subject_identity_id")
    private UUID subjectIdentityId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;
    @Column(name = "current_stage", nullable = false)
    private int currentStage;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "outcome_comment")
    private String outcomeComment;

    protected ApprovalProcess() {
    }

    ApprovalProcess(String subjectType, UUID subjectId, String title, UUID requesterId, UUID subjectIdentityId,
                    Instant expiresAt) {
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.title = title;
        this.requesterId = requesterId;
        this.subjectIdentityId = subjectIdentityId;
        this.expiresAt = expiresAt;
    }

    void advanceTo(int stage) { this.currentStage = stage; }

    void complete(Status status, String comment) {
        this.status = status;
        this.completedAt = Instant.now();
        this.outcomeComment = comment;
    }

    boolean pending() { return status == Status.PENDING; }

    public String getSubjectType() { return subjectType; }
    public UUID getSubjectId() { return subjectId; }
    public String getTitle() { return title; }
    public UUID getRequesterId() { return requesterId; }
    public UUID getSubjectIdentityId() { return subjectIdentityId; }
    public Status getStatus() { return status; }
    public int getCurrentStage() { return currentStage; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCompletedAt() { return completedAt; }
    public String getOutcomeComment() { return outcomeComment; }
}
