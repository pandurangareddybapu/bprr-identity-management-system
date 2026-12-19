package tech.bprr.iam.privacy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "privacy", name = "data_subject_request")
public class DataSubjectRequest extends TenantScopedEntity {

    public enum Type { ACCESS, EXPORT, RECTIFICATION, ERASURE, RESTRICTION }
    public enum Status { RECEIVED, PENDING_APPROVAL, IN_PROGRESS, COMPLETED, REJECTED }

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.RECEIVED;
    private String details;
    @Column(name = "due_at", nullable = false)
    private Instant dueAt;
    @Column(name = "approval_process_id")
    private UUID approvalProcessId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "export_data", columnDefinition = "jsonb")
    private Map<String, Object> exportData;
    @Column(name = "handled_by")
    private UUID handledBy;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "rejection_reason")
    private String rejectionReason;

    protected DataSubjectRequest() {
    }

    DataSubjectRequest(UUID identityId, Type type, String details, Instant dueAt) {
        this.identityId = identityId;
        this.type = type;
        this.details = details;
        this.dueAt = dueAt;
    }

    void awaitApproval(UUID processId) {
        status = Status.PENDING_APPROVAL;
        approvalProcessId = processId;
    }

    void inProgress() { status = Status.IN_PROGRESS; }

    void complete(UUID by, Map<String, Object> export) {
        requireOpen();
        status = Status.COMPLETED;
        handledBy = by;
        completedAt = Instant.now();
        exportData = export;
    }

    void reject(UUID by, String reason) {
        requireOpen();
        status = Status.REJECTED;
        handledBy = by;
        completedAt = Instant.now();
        rejectionReason = reason;
    }

    private void requireOpen() {
        if (status == Status.COMPLETED || status == Status.REJECTED) {
            throw ApiException.rule("dsr_closed", "Request is already closed");
        }
    }

    public UUID getIdentityId() { return identityId; }
    public Type getType() { return type; }
    public Status getStatus() { return status; }
    public String getDetails() { return details; }
    public Instant getDueAt() { return dueAt; }
    public UUID getApprovalProcessId() { return approvalProcessId; }
    public Map<String, Object> getExportData() { return exportData; }
    public UUID getHandledBy() { return handledBy; }
    public Instant getCompletedAt() { return completedAt; }
    public String getRejectionReason() { return rejectionReason; }
}
