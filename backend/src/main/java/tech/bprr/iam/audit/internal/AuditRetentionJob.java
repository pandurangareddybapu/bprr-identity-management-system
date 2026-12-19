package tech.bprr.iam.audit.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/**
 * Applies tenant-specific audit retention. Purged ranges are summarised in a checkpoint so the remaining chain
 * stays verifiable. Export evidence before retention elapses if longer storage is required.
 */
@Component
class AuditRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(AuditRetentionJob.class);

    private final JdbcTemplate jdbc;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;

    AuditRetentionJob(JdbcTemplate jdbc, TenantRegistry tenants, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tenants = tenants;
        this.tx = tx;
    }

    @Scheduled(cron = "${iam.jobs.audit-retention-cron:0 30 2 * * *}")
    void purgeExpired() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            int days = tenants.require(tenantId).policy().auditRetentionDays();
            Instant cutoff = Instant.now().minus(days, ChronoUnit.DAYS);
            Integer purged = tx.execute(status -> purge(tenantId, cutoff));
            if (purged != null && purged > 0) {
                log.info("Purged {} audit events for tenant {} older than {} days", purged, tenantId, days);
            }
        }
    }

    int purge(UUID tenantId, Instant cutoff) {
        Map<String, Object> last = jdbc.queryForList("""
                SELECT sequence_no, hash FROM audit.audit_event WHERE tenant_id = ? AND occurred_at < ?
                ORDER BY sequence_no DESC LIMIT 1""", tenantId, Timestamp.from(cutoff)).stream().findFirst()
                .orElse(null);
        if (last == null) {
            return 0;
        }
        long seq = ((Number) last.get("sequence_no")).longValue();
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 7))", Object.class, tenantId.toString());
        jdbc.queryForObject("SELECT set_config('iam.audit_purge', 'on', true)", String.class);
        int deleted = jdbc.update("DELETE FROM audit.audit_event WHERE tenant_id = ? AND sequence_no <= ?", tenantId,
                seq);
        jdbc.update("""
                INSERT INTO audit.chain_checkpoint (tenant_id, last_sequence, last_hash, purged_at) VALUES (?,?,?,now())
                ON CONFLICT (tenant_id) DO UPDATE SET last_sequence = excluded.last_sequence,
                    last_hash = excluded.last_hash, purged_at = excluded.purged_at""", tenantId, seq, last.get("hash"));
        jdbc.queryForObject("SELECT set_config('iam.audit_purge', 'off', true)", String.class);
        return deleted;
    }
}
