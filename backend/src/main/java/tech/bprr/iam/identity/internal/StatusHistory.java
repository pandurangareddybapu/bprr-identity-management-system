package tech.bprr.iam.identity.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;

/** Append-only lifecycle history per identity. */
@Component
public class StatusHistory {

    public record Entry(LifecycleStatus from, LifecycleStatus to, String reason, UUID changedBy, Instant changedAt) {
    }

    private final JdbcTemplate jdbc;

    StatusHistory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void append(UUID identityId, LifecycleStatus from, LifecycleStatus to, String reason) {
        jdbc.update("""
                INSERT INTO identity.identity_status_history (id, tenant_id, identity_id, from_status, to_status, reason,
                    changed_by, changed_at) VALUES (?,?,?,?,?,?,?,?)""", Ids.newId(), TenantContext.require(),
                identityId, from == null ? null : from.name(), to.name(), reason, Actors.actorIdOrSystem(),
                Timestamp.from(Instant.now()));
    }

    public List<Entry> of(UUID identityId) {
        return jdbc.query("""
                SELECT from_status, to_status, reason, changed_by, changed_at FROM identity.identity_status_history
                WHERE tenant_id = ? AND identity_id = ? ORDER BY changed_at DESC""",
                (rs, i) -> new Entry(rs.getString(1) == null ? null : LifecycleStatus.valueOf(rs.getString(1)),
                        LifecycleStatus.valueOf(rs.getString(2)), rs.getString(3), rs.getObject(4, UUID.class),
                        rs.getTimestamp(5).toInstant()), TenantContext.require(), identityId);
    }
}
