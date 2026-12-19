package tech.bprr.iam.risk.internal;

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
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "risk", name = "alert")
public class RiskAlert extends TenantScopedEntity {

    public enum Status { OPEN, ACKNOWLEDGED, RESOLVED, FALSE_POSITIVE }

    @Column(name = "identity_id")
    private UUID identityId;
    @Column(nullable = false)
    private String severity;
    @Column(nullable = false)
    private String title;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.OPEN;
    @Column(name = "assignee_id")
    private UUID assigneeId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> notes = new ArrayList<>();
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected RiskAlert() {
    }

    RiskAlert(UUID identityId, String severity, String title) {
        this.identityId = identityId;
        this.severity = severity;
        this.title = title;
    }

    void update(Status status, UUID assignee, String note, UUID by) {
        if (status != null) {
            this.status = status;
            if (status == Status.RESOLVED || status == Status.FALSE_POSITIVE) {
                resolvedAt = Instant.now();
            }
        }
        if (assignee != null) {
            this.assigneeId = assignee;
        }
        if (note != null && !note.isBlank()) {
            notes = new ArrayList<>(notes);
            notes.add(Map.of("by", by.toString(), "at", Instant.now().toString(), "note", note));
        }
    }

    public UUID getIdentityId() { return identityId; }
    public String getSeverity() { return severity; }
    public String getTitle() { return title; }
    public Status getStatus() { return status; }
    public UUID getAssigneeId() { return assigneeId; }
    public List<Map<String, Object>> getNotes() { return notes; }
    public Instant getResolvedAt() { return resolvedAt; }
}
