package tech.bprr.iam.reporting.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional(readOnly = true)
public class ReportService {

    public static final Set<String> REPORTS = Set.of("identities", "lifecycle", "mfa", "logins",
            "application-adoption", "access-requests", "provisioning", "access-reviews", "audit-activity",
            "privileged-access");

    private final JdbcTemplate jdbc;

    ReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> run(String name, int days) {
        UUID t = TenantContext.require();
        int window = Math.clamp(days, 1, 365);
        Timestamp since = Timestamp.from(Instant.now().minus(Duration.ofDays(window)));
        return switch (name) {
            case "identities" -> jdbc.queryForList("""
                    SELECT identity_type, lifecycle_status, count(*) AS count FROM identity.identity
                    WHERE tenant_id = ? GROUP BY 1, 2 ORDER BY 1, 2""", t);
            case "lifecycle" -> jdbc.queryForList("""
                    SELECT date_trunc('day', created_at)::date AS day, event_type, count(*) AS count
                    FROM lifecycle.lifecycle_event WHERE tenant_id = ? AND created_at >= ? GROUP BY 1, 2 ORDER BY 1, 2""",
                    t, since);
            case "mfa" -> jdbc.queryForList("""
                    SELECT identity_type, count(*) AS active_interactive,
                           count(*) FILTER (WHERE mfa_enrolled) AS mfa_enrolled,
                           round(100.0 * count(*) FILTER (WHERE mfa_enrolled) / NULLIF(count(*), 0), 1) AS mfa_pct,
                           count(*) FILTER (WHERE privileged AND NOT mfa_enrolled) AS privileged_without_mfa
                    FROM identity.identity WHERE tenant_id = ? AND lifecycle_status = 'ACTIVE'
                      AND identity_type NOT IN ('SERVICE_ACCOUNT', 'WORKLOAD') GROUP BY 1 ORDER BY 1""", t);
            case "logins" -> jdbc.queryForList("""
                    SELECT date_trunc('day', occurred_at)::date AS day,
                           count(*) FILTER (WHERE event_type = 'LOGIN') AS successful,
                           count(*) FILTER (WHERE event_type = 'LOGIN_ERROR') AS failed,
                           count(DISTINCT identity_id) FILTER (WHERE event_type = 'LOGIN') AS distinct_users
                    FROM session.auth_event WHERE tenant_id = ? AND occurred_at >= ? GROUP BY 1 ORDER BY 1""", t, since);
            case "application-adoption" -> jdbc.queryForList("""
                    SELECT client_id, count(*) AS logins, count(DISTINCT identity_id) AS distinct_users,
                           max(occurred_at) AS last_login
                    FROM session.auth_event WHERE tenant_id = ? AND event_type IN ('LOGIN', 'CODE_TO_TOKEN', 'CLIENT_LOGIN')
                      AND occurred_at >= ? GROUP BY 1 ORDER BY 2 DESC""", t, since);
            case "access-requests" -> jdbc.queryForList("""
                    SELECT status, count(*) AS count,
                           round(avg(EXTRACT(EPOCH FROM (decided_at - created_at)) / 3600)::numeric, 1) AS avg_hours_to_decision
                    FROM access_request.access_request WHERE tenant_id = ? AND created_at >= ? GROUP BY 1 ORDER BY 1""",
                    t, since);
            case "provisioning" -> jdbc.queryForList("""
                    SELECT c.name AS connector, j.operation, j.status, count(*) AS count
                    FROM provisioning.provisioning_job j JOIN provisioning.connector c ON c.id = j.connector_id
                    WHERE j.tenant_id = ? AND j.created_at >= ? GROUP BY 1, 2, 3 ORDER BY 1, 2, 3""", t, since);
            case "access-reviews" -> jdbc.queryForList("""
                    SELECT r.name, r.status, r.due_at, count(i.id) AS items,
                           count(i.id) FILTER (WHERE i.decision = 'CERTIFY') AS certified,
                           count(i.id) FILTER (WHERE i.decision IN ('REVOKE', 'NOT_REVIEWED_REVOKED')) AS revoked,
                           count(i.id) FILTER (WHERE i.decision = 'PENDING') AS pending
                    FROM governance.access_review r LEFT JOIN governance.access_review_item i ON i.review_id = r.id
                    WHERE r.tenant_id = ? GROUP BY r.id, r.name, r.status, r.due_at ORDER BY r.due_at DESC""", t);
            case "audit-activity" -> jdbc.queryForList("""
                    SELECT action, outcome, count(*) AS count FROM audit.audit_event
                    WHERE tenant_id = ? AND occurred_at >= ? GROUP BY 1, 2 ORDER BY 3 DESC LIMIT 200""", t, since);
            case "privileged-access" -> jdbc.queryForList("""
                    SELECT status, emergency, count(*) AS count FROM privileged.access_request
                    WHERE tenant_id = ? AND created_at >= ? GROUP BY 1, 2 ORDER BY 1, 2""", t, since);
            default -> throw ApiException.notFound("Report", name);
        };
    }

    public Map<String, Object> summary() {
        UUID t = TenantContext.require();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("activeIdentities", count("SELECT count(*) FROM identity.identity WHERE tenant_id = ? AND lifecycle_status = 'ACTIVE'", t));
        m.put("privilegedIdentities", count("SELECT count(*) FROM identity.identity WHERE tenant_id = ? AND privileged AND lifecycle_status = 'ACTIVE'", t));
        m.put("mfaEnrolledPct", jdbc.queryForObject("""
                SELECT coalesce(round(100.0 * count(*) FILTER (WHERE mfa_enrolled) / NULLIF(count(*), 0), 1), 0)
                FROM identity.identity WHERE tenant_id = ? AND lifecycle_status = 'ACTIVE'
                  AND identity_type NOT IN ('SERVICE_ACCOUNT', 'WORKLOAD')""", Object.class, t));
        m.put("applications", count("SELECT count(*) FROM application.application WHERE tenant_id = ? AND status = 'ACTIVE'", t));
        m.put("pendingAccessRequests", count("SELECT count(*) FROM access_request.access_request WHERE tenant_id = ? AND status = 'PENDING_APPROVAL'", t));
        m.put("overdueApprovals", count("SELECT count(*) FROM workflow.approval_task WHERE tenant_id = ? AND status = 'PENDING' AND due_at < now()", t));
        m.put("openFindings", count("SELECT count(*) FROM governance.finding WHERE tenant_id = ? AND status = 'OPEN'", t));
        m.put("openRiskAlerts", count("SELECT count(*) FROM risk.alert WHERE tenant_id = ? AND status IN ('OPEN','ACKNOWLEDGED')", t));
        m.put("failedProvisioningJobs", count("SELECT count(*) FROM provisioning.provisioning_job WHERE tenant_id = ? AND status = 'DEAD'", t));
        m.put("loginsLast24h", count("SELECT count(*) FROM session.auth_event WHERE tenant_id = ? AND event_type = 'LOGIN' AND occurred_at > now() - interval '24 hours'", t));
        m.put("failedLoginsLast24h", count("SELECT count(*) FROM session.auth_event WHERE tenant_id = ? AND event_type = 'LOGIN_ERROR' AND occurred_at > now() - interval '24 hours'", t));
        return m;
    }

    private long count(String sql, UUID t) {
        Long n = jdbc.queryForObject(sql, Long.class, t);
        return n == null ? 0 : n;
    }
}
