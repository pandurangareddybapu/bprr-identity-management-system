package tech.bprr.iam.provisioning.internal;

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

/** ProvisioningJob(job_id, connector_id, status, correlation_id) with retry bookkeeping. */
@Entity
@Table(schema = "provisioning", name = "provisioning_job")
public class ProvisioningJob extends TenantScopedEntity {

    public enum Operation { SYNC, DEPROVISION, RECONCILE }
    public enum Status { PENDING, RUNNING, SUCCEEDED, FAILED, DEAD, CANCELLED }

    @Column(name = "connector_id", nullable = false)
    private UUID connectorId;
    @Column(name = "identity_id")
    private UUID identityId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Operation operation;
    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;
    private int attempts;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt = Instant.now();
    @Column(name = "locked_at")
    private Instant lockedAt;
    @Column(name = "last_error")
    private String lastError;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> result = new HashMap<>();
    @Column(name = "correlation_id", nullable = false)
    private String correlationId;
    @Column(name = "trigger_reason")
    private String triggerReason;
    @Column(name = "completed_at")
    private Instant completedAt;

    protected ProvisioningJob() {
    }

    public UUID getConnectorId() { return connectorId; }
    public UUID getIdentityId() { return identityId; }
    public Operation getOperation() { return operation; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Status getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getLockedAt() { return lockedAt; }
    public String getLastError() { return lastError; }
    public Map<String, Object> getResult() { return result; }
    public String getCorrelationId() { return correlationId; }
    public String getTriggerReason() { return triggerReason; }
    public Instant getCompletedAt() { return completedAt; }
}
