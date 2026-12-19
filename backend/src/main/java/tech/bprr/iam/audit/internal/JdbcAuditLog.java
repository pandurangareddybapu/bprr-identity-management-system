package tech.bprr.iam.audit.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.RequestMetadata;

/** Writes hash-chained audit events. A per-tenant advisory lock serialises chain appends. */
@Service
class JdbcAuditLog implements AuditLog {

    private final JdbcTemplate jdbc;

    JdbcAuditLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEntry entry) {
        append(TenantContext.current().orElse(PLATFORM_TENANT), entry);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID tenantId, AuditEntry entry) {
        append(tenantId, entry);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(UUID tenantId, AuditEntry entry) {
        append(tenantId, entry);
    }

    @SuppressWarnings("unchecked")
    private void append(UUID tenantId, AuditEntry entry) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 7))", Object.class,
                tenantId.toString());
        Map<String, Object> last = jdbc.queryForList(
                "SELECT sequence_no, hash FROM audit.audit_event WHERE tenant_id = ? ORDER BY sequence_no DESC LIMIT 1",
                tenantId).stream().findFirst().orElse(null);
        long seq;
        String prevHash;
        if (last != null) {
            seq = ((Number) last.get("sequence_no")).longValue() + 1;
            prevHash = (String) last.get("hash");
        } else {
            Map<String, Object> cp = jdbc.queryForList(
                    "SELECT last_sequence, last_hash FROM audit.chain_checkpoint WHERE tenant_id = ?", tenantId)
                    .stream().findFirst().orElse(null);
            seq = cp == null ? 1 : ((Number) cp.get("last_sequence")).longValue() + 1;
            prevHash = cp == null ? AuditChain.GENESIS : (String) cp.get("last_hash");
        }

        CurrentActor actor = Actors.current().orElse(null);
        UUID actorId = actor == null || actor.identityId() == null ? Actors.SYSTEM : actor.identityId();
        String actorType = actor == null ? "SYSTEM" : actor.platformOperator() ? "PLATFORM_OPERATOR"
                : actor.identityId() == null ? "CLIENT" : "IDENTITY";
        RequestMetadata.Data req = RequestMetadata.current().orElse(null);
        String correlationId = RequestMetadata.correlationId();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        // Round-trip through JSON so the hashed structure equals what is read back from JSONB.
        Map<String, Object> details = Json.read(Json.write(Redactor.redact(entry.details())), Map.class);
        if (actor != null && actor.platformOperator()) {
            details.put("platformOperatorSubject", actor.subject());
        }
        String source = req == null ? "system" : "api";
        String ip = req == null ? null : req.clientIp();
        String ua = req == null ? null : req.userAgent();
        String hash = AuditChain.hash(new AuditChain.Fields(prevHash, seq, tenantId, now, actorId, actorType,
                entry.subjectId(), entry.action(), entry.resourceType(), entry.resourceId(), entry.outcome().name(),
                entry.reason(), correlationId, source, ip, ua, details));

        jdbc.update("""
                INSERT INTO audit.audit_event (id, tenant_id, sequence_no, occurred_at, actor_id, actor_type, subject_id,
                    action, resource_type, resource_id, outcome, reason, correlation_id, source, client_ip, user_agent,
                    details, prev_hash, hash)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?)
                """, Ids.newId(), tenantId, seq, Timestamp.from(now), actorId, actorType, entry.subjectId(),
                entry.action(), entry.resourceType(), entry.resourceId(), entry.outcome().name(), entry.reason(),
                correlationId, source, ip, ua, Json.write(details), prevHash, hash);
    }
}
