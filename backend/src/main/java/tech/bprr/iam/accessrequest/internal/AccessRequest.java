package tech.bprr.iam.accessrequest.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "access_request", name = "access_request")
public class AccessRequest extends TenantScopedEntity {

    public enum Status { PENDING_APPROVAL, APPROVED, REJECTED, CANCELLED, EXPIRED, FULFILLED, PARTIALLY_FULFILLED,
        FAILED }

    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;
    @Column(name = "subject_identity_id", nullable = false)
    private UUID subjectIdentityId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING_APPROVAL;
    @Column(nullable = false)
    private String justification;
    @Column(name = "requested_days")
    private Integer requestedDays;
    @Column(name = "approval_process_id")
    private UUID approvalProcessId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sod_findings", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> sodFindings = new ArrayList<>();
    @Column(name = "resubmitted_from")
    private UUID resubmittedFrom;
    @Column(name = "decided_at")
    private Instant decidedAt;
    @Column(name = "fulfilled_at")
    private Instant fulfilledAt;
    @Column(name = "outcome_comment")
    private String outcomeComment;

    protected AccessRequest() {
    }

    AccessRequest(UUID requesterId, UUID subjectIdentityId, String justification, Integer requestedDays,
                  UUID resubmittedFrom) {
        this.requesterId = requesterId;
        this.subjectIdentityId = subjectIdentityId;
        this.justification = justification;
        this.requestedDays = requestedDays;
        this.resubmittedFrom = resubmittedFrom;
    }

    void attachProcess(UUID processId, List<Map<String, Object>> findings) {
        this.approvalProcessId = processId;
        this.sodFindings = new ArrayList<>(findings);
    }

    void decided(Status status, String comment) {
        if (this.status != Status.PENDING_APPROVAL) {
            throw ApiException.rule("request_closed", "Request is no longer pending");
        }
        this.status = status;
        this.decidedAt = Instant.now();
        this.outcomeComment = comment;
    }

    void fulfilled(Status status) {
        this.status = status;
        this.fulfilledAt = Instant.now();
    }

    boolean requiresMitigation() {
        return sodFindings.stream().anyMatch(f -> Boolean.TRUE.equals(f.get("blocking")));
    }

    public UUID getRequesterId() { return requesterId; }
    public UUID getSubjectIdentityId() { return subjectIdentityId; }
    public Status getStatus() { return status; }
    public String getJustification() { return justification; }
    public Integer getRequestedDays() { return requestedDays; }
    public UUID getApprovalProcessId() { return approvalProcessId; }
    public List<Map<String, Object>> getSodFindings() { return sodFindings; }
    public UUID getResubmittedFrom() { return resubmittedFrom; }
    public Instant getDecidedAt() { return decidedAt; }
    public Instant getFulfilledAt() { return fulfilledAt; }
    public String getOutcomeComment() { return outcomeComment; }
}
