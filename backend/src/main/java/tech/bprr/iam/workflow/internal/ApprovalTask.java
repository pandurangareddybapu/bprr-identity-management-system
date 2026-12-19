package tech.bprr.iam.workflow.internal;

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
@Table(schema = "workflow", name = "approval_task")
public class ApprovalTask extends TenantScopedEntity {

    public enum Status { PENDING, APPROVED, REJECTED, REASSIGNED, ESCALATED, CANCELLED }

    @Column(name = "process_id", nullable = false)
    private UUID processId;
    @Column(name = "stage_id", nullable = false)
    private UUID stageId;
    @Column(name = "assignee_id", nullable = false)
    private UUID assigneeId;
    @Column(name = "original_assignee_id")
    private UUID originalAssigneeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;
    @Column(name = "due_at", nullable = false)
    private Instant dueAt;
    @Column(name = "reminded_at")
    private Instant remindedAt;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "decision_comment")
    private String decisionComment;

    protected ApprovalTask() {
    }

    ApprovalTask(UUID processId, UUID stageId, UUID assigneeId, UUID originalAssigneeId, Instant dueAt) {
        this.processId = processId;
        this.stageId = stageId;
        this.assigneeId = assigneeId;
        this.originalAssigneeId = originalAssigneeId;
        this.dueAt = dueAt;
    }

    void decide(boolean approve, String comment) {
        requirePending();
        status = approve ? Status.APPROVED : Status.REJECTED;
        decidedAt = Instant.now();
        decisionComment = comment;
    }

    void close(Status terminal, String comment) {
        requirePending();
        status = terminal;
        decidedAt = Instant.now();
        decisionComment = comment;
    }

    void reminded() { remindedAt = Instant.now(); }

    boolean isPending() { return status == Status.PENDING; }

    private void requirePending() {
        if (status != Status.PENDING) {
            throw ApiException.rule("task_closed", "Task is no longer pending");
        }
    }

    public UUID getProcessId() { return processId; }
    public UUID getStageId() { return stageId; }
    public UUID getAssigneeId() { return assigneeId; }
    public UUID getOriginalAssigneeId() { return originalAssigneeId; }
    public Status getStatus() { return status; }
    public Instant getDueAt() { return dueAt; }
    public Instant getRemindedAt() { return remindedAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionComment() { return decisionComment; }
}
