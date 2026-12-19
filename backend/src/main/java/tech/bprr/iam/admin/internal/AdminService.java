package tech.bprr.iam.admin.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional
public class AdminService {

    private final JdbcTemplate jdbc;
    private final AuditLog audit;
    private final HealthEndpoint health;

    AdminService(JdbcTemplate jdbc, AuditLog audit, HealthEndpoint health) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.health = health;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> flags() {
        return jdbc.queryForList("SELECT flag_key, enabled, description, updated_at FROM admin.feature_flag "
                + "WHERE tenant_id = ? ORDER BY flag_key", TenantContext.require());
    }

    @Transactional(readOnly = true)
    public boolean enabled(String key) {
        return Boolean.TRUE.equals(jdbc.queryForList("SELECT enabled FROM admin.feature_flag WHERE tenant_id = ? "
                + "AND flag_key = ?", Boolean.class, TenantContext.require(), key).stream().findFirst().orElse(false));
    }

    public void setFlag(String key, boolean enabled, String description) {
        if (!key.matches("^[a-z][a-z0-9.-]{2,63}$")) {
            throw ApiException.badRequest("invalid_flag", "Flag keys are lowercase, 3-64 chars");
        }
        jdbc.update("""
                INSERT INTO admin.feature_flag (id, tenant_id, flag_key, enabled, description, version, created_at,
                    created_by, updated_at, updated_by) VALUES (?,?,?,?,?,0,now(),?,now(),?)
                ON CONFLICT (tenant_id, flag_key) DO UPDATE SET enabled = excluded.enabled,
                    description = coalesce(excluded.description, admin.feature_flag.description), updated_at = now(),
                    updated_by = excluded.updated_by, version = admin.feature_flag.version + 1""",
                Ids.newId(), TenantContext.require(), key, enabled, description, Actors.actorIdOrSystem(),
                Actors.actorIdOrSystem());
        audit.record(AuditEntry.of("admin.feature_flag_set", "feature_flag", key).detail("enabled", enabled).build());
    }

    /** Tenant operations dashboard. */
    @Transactional(readOnly = true)
    public Map<String, Object> operations() {
        UUID t = TenantContext.require();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provisioningQueue", jdbc.queryForList("SELECT status, count(*) AS count FROM provisioning.provisioning_job "
                + "WHERE tenant_id = ? AND status IN ('PENDING','RUNNING','DEAD') GROUP BY 1", t));
        m.put("notificationQueue", jdbc.queryForList("SELECT status, count(*) AS count FROM notification.notification "
                + "WHERE tenant_id = ? AND status IN ('PENDING','DEAD') GROUP BY 1", t));
        m.put("lastAuthEventIngest", jdbc.queryForList("SELECT to_timestamp(last_time_ms / 1000.0) AS at "
                + "FROM session.event_cursor WHERE tenant_id = ?", t));
        return m;
    }

    /** Platform-wide dashboard for operators. */
    @Transactional(readOnly = true)
    public Map<String, Object> platform() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("health", health.health().getStatus().getCode());
        m.put("tenants", jdbc.queryForList("SELECT status, count(*) AS count FROM tenant.tenant GROUP BY 1"));
        m.put("outboxIncomplete", jdbc.queryForObject(
                "SELECT count(*) FROM public.event_publication WHERE completion_date IS NULL", Long.class));
        m.put("outboxOldestIncomplete", jdbc.queryForObject(
                "SELECT min(publication_date) FROM public.event_publication WHERE completion_date IS NULL",
                java.sql.Timestamp.class));
        m.put("deadProvisioningJobs", jdbc.queryForObject(
                "SELECT count(*) FROM provisioning.provisioning_job WHERE status = 'DEAD'", Long.class));
        m.put("deadNotifications", jdbc.queryForObject(
                "SELECT count(*) FROM notification.notification WHERE status = 'DEAD'", Long.class));
        return m;
    }
}
