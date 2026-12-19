package tech.bprr.iam.workflow.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "workflow", name = "approval_stage")
public class ApprovalStage extends TenantScopedEntity {

    public enum Status { WAITING, ACTIVE, APPROVED, REJECTED, CANCELLED }

    @Column(name = "process_id", nullable = false)
    private UUID processId;
    @Column(name = "stage_order", nullable = false)
    private int order;
    @Column(nullable = false)
    private String name;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "approver_ids", nullable = false, columnDefinition = "jsonb")
    private List<UUID> approverIds = new ArrayList<>();
    @Column(name = "min_approvals", nullable = false)
    private int minApprovals;
    @Column(name = "sla_hours", nullable = false)
    private int slaHours;
    @Column(name = "escalation_approver_id")
    private UUID escalationApproverId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.WAITING;
    private int approvals;

    protected ApprovalStage() {
    }

    ApprovalStage(UUID processId, int order, String name, List<UUID> approverIds, int minApprovals, int slaHours,
                  UUID escalationApproverId) {
        this.processId = processId;
        this.order = order;
        this.name = name;
        this.approverIds = new ArrayList<>(approverIds);
        this.minApprovals = minApprovals;
        this.slaHours = slaHours;
        this.escalationApproverId = escalationApproverId;
    }

    void activate() { status = Status.ACTIVE; }

    /** @return true when quorum is reached */
    boolean recordApproval() {
        approvals++;
        if (approvals >= minApprovals) {
            status = Status.APPROVED;
            return true;
        }
        return false;
    }

    void reject() { status = Status.REJECTED; }
    void cancel() { if (status == Status.ACTIVE || status == Status.WAITING) status = Status.CANCELLED; }

    public UUID getProcessId() { return processId; }
    public int getOrder() { return order; }
    public String getName() { return name; }
    public List<UUID> getApproverIds() { return approverIds; }
    public int getMinApprovals() { return minApprovals; }
    public int getSlaHours() { return slaHours; }
    public UUID getEscalationApproverId() { return escalationApproverId; }
    public Status getStatus() { return status; }
    public int getApprovals() { return approvals; }
}
