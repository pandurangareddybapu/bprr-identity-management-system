package tech.bprr.iam.provisioning.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.RequestMetadata;

/**
 * Durable job queue on PostgreSQL. Enqueue coalesces on the idempotency key while a job is pending; workers
 * claim with {@code FOR UPDATE SKIP LOCKED} so several instances share the load safely.
 */
@Component
class JobQueue {

    static final int MAX_ATTEMPTS = 8;

    record Claimed(UUID id, UUID tenantId, UUID connectorId, UUID identityId, String operation, int attempts,
                   String correlationId) {
    }

    private final JdbcTemplate jdbc;

    JobQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if a new job was created, false if an equivalent job is already pending */
    boolean enqueue(UUID connectorId, UUID identityId, ProvisioningJob.Operation op, String reason) {
        String key = op + ":" + connectorId + ":" + (identityId == null ? "-" : identityId);
        int n = jdbc.update("""
                INSERT INTO provisioning.provisioning_job (id, tenant_id, connector_id, identity_id, operation,
                    idempotency_key, status, attempts, next_attempt_at, correlation_id, trigger_reason, version,
                    created_at, created_by, updated_at, updated_by)
                VALUES (?,?,?,?,?,?,'PENDING',0,now(),?,?,0,now(),?,now(),?)
                ON CONFLICT (tenant_id, idempotency_key) WHERE status IN ('PENDING','RUNNING') DO NOTHING""",
                Ids.newId(), TenantContext.require(), connectorId, identityId, op.name(), key,
                RequestMetadata.correlationId(), reason, Actors.actorIdOrSystem(), Actors.actorIdOrSystem());
        return n == 1;
    }

    List<Claimed> claim(int batch) {
        return jdbc.query("""
                UPDATE provisioning.provisioning_job j SET status = 'RUNNING', locked_at = now(),
                    attempts = attempts + 1, updated_at = now(), version = version + 1
                WHERE id IN (SELECT id FROM provisioning.provisioning_job
                             WHERE status = 'PENDING' AND next_attempt_at <= now()
                             ORDER BY next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING id, tenant_id, connector_id, identity_id, operation, attempts, correlation_id""",
                (rs, i) -> new Claimed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5), rs.getInt(6),
                        rs.getString(7)), batch);
    }

    void succeed(UUID jobId, Object result) {
        jdbc.update("""
                UPDATE provisioning.provisioning_job SET status = 'SUCCEEDED', completed_at = now(), last_error = NULL,
                    result = ?::jsonb, updated_at = now(), version = version + 1 WHERE id = ?""",
                Json.write(result), jobId);
    }

    /** @return true if the job is now dead (no more retries) */
    boolean fail(UUID jobId, int attempts, String error, boolean retryable) {
        boolean dead = !retryable || attempts >= MAX_ATTEMPTS;
        long backoffSeconds = Math.min(6 * 3600, (long) Math.pow(2, attempts) * 30);
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(1, backoffSeconds / 5));
        jdbc.update("""
                UPDATE provisioning.provisioning_job SET status = ?, last_error = ?, next_attempt_at = ?,
                    completed_at = CASE WHEN ? THEN now() ELSE NULL END, updated_at = now(), version = version + 1
                WHERE id = ?""", dead ? "DEAD" : "PENDING", truncate(error),
                Timestamp.from(Instant.now().plus(Duration.ofSeconds(backoffSeconds + jitter))), dead, jobId);
        return dead;
    }

    /** Returns jobs stuck in RUNNING (worker crash) to the queue. */
    int releaseStale(Duration olderThan) {
        return jdbc.update("""
                UPDATE provisioning.provisioning_job SET status = 'PENDING', next_attempt_at = now(), locked_at = NULL,
                    updated_at = now(), version = version + 1
                WHERE status = 'RUNNING' AND locked_at < ?""", Timestamp.from(Instant.now().minus(olderThan)));
    }

    void retry(UUID jobId) {
        jdbc.update("""
                UPDATE provisioning.provisioning_job SET status = 'PENDING', attempts = 0, next_attempt_at = now(),
                    last_error = NULL, completed_at = NULL, updated_at = now(), version = version + 1
                WHERE id = ? AND tenant_id = ? AND status IN ('DEAD','FAILED','CANCELLED')""", jobId,
                TenantContext.require());
    }

    void cancel(UUID jobId) {
        jdbc.update("""
                UPDATE provisioning.provisioning_job SET status = 'CANCELLED', completed_at = now(), updated_at = now(),
                    version = version + 1 WHERE id = ? AND tenant_id = ? AND status IN ('PENDING','DEAD','FAILED')""",
                jobId, TenantContext.require());
    }

    private static String truncate(String s) {
        return s == null ? null : s.substring(0, Math.min(2000, s.length()));
    }
}
