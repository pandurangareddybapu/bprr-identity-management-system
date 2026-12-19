package tech.bprr.iam.governance.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Governance detective-control finding (dormant, orphan, SoD conflict, expiring sponsor...). */
@Entity
@Table(schema = "governance", name = "finding")
public class Finding extends TenantScopedEntity {

    public enum Type { DORMANT_ACCOUNT, ORPHAN_ACCOUNT, SOD_CONFLICT, PRIVILEGED_WITHOUT_MFA }
    public enum Status { OPEN, RESOLVED, RISK_ACCEPTED }

    @Enumerated(EnumType.STRING)
    @Column(name = "finding_type", nullable = false)
    private Type type;
    @Column(name = "identity_id")
    private UUID identityId;
    @Column(nullable = false)
    private String reference;
    @Column(nullable = false)
    private String severity;
    @Column(nullable = false)
    private String summary;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> details = new HashMap<>();
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.OPEN;
    private String resolution;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolved_at")
    private Instant resolvedAt;
    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt = Instant.now();

    protected Finding() {
    }

    Finding(Type type, UUID identityId, String reference, String severity, String summary,
            Map<String, Object> details) {
        this.type = type;
        this.identityId = identityId;
        this.reference = reference;
        this.severity = severity;
        this.summary = summary;
        this.details = new HashMap<>(details);
    }

    void seen() { lastSeenAt = Instant.now(); }

    void close(Status status, String resolution, UUID by) {
        this.status = status;
        this.resolution = resolution;
        this.resolvedBy = by;
        this.resolvedAt = Instant.now();
    }

    public Type getType() { return type; }
    public UUID getIdentityId() { return identityId; }
    public String getReference() { return reference; }
    public String getSeverity() { return severity; }
    public String getSummary() { return summary; }
    public Map<String, Object> getDetails() { return details; }
    public Status getStatus() { return status; }
    public String getResolution() { return resolution; }
    public UUID getResolvedBy() { return resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
}
