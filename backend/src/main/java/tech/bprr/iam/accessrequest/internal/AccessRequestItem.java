package tech.bprr.iam.accessrequest.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "access_request", name = "access_request_item")
public class AccessRequestItem extends TenantScopedEntity {

    public enum Status { REQUESTED, GRANTED, FAILED, NOT_GRANTED }

    @Column(name = "request_id", nullable = false)
    private UUID requestId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(name = "role_name", nullable = false)
    private String roleName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.REQUESTED;
    @Column(name = "assignment_id")
    private UUID assignmentId;
    @Column(name = "failure_reason")
    private String failureReason;

    protected AccessRequestItem() {
    }

    AccessRequestItem(UUID requestId, UUID roleId, String roleName) {
        this.requestId = requestId;
        this.roleId = roleId;
        this.roleName = roleName;
    }

    void granted(UUID assignmentId) {
        this.status = Status.GRANTED;
        this.assignmentId = assignmentId;
    }

    void failed(String reason) {
        this.status = Status.FAILED;
        this.failureReason = reason;
    }

    void notGranted() { this.status = Status.NOT_GRANTED; }

    public UUID getRequestId() { return requestId; }
    public UUID getRoleId() { return roleId; }
    public String getRoleName() { return roleName; }
    public Status getStatus() { return status; }
    public UUID getAssignmentId() { return assignmentId; }
    public String getFailureReason() { return failureReason; }
}
