package tech.bprr.iam.audit.internal;

import java.io.IOException;
import java.io.Writer;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.web.Csv;
import tech.bprr.iam.shared.web.PageResponse;

/** Tenant-scoped audit search, export and chain verification. */
@Service
@Transactional(readOnly = true)
public class AuditQueryService {

    private final JdbcTemplate jdbc;

    AuditQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record AuditEventView(UUID id, long sequenceNo, Instant occurredAt, UUID actorId, String actorType,
                                 UUID subjectId, String action, String resourceType, String resourceId,
                                 String outcome, String reason, String correlationId, String source,
                                 String clientIp, Map<String, Object> details, String hash) {
    }

    public record AuditFilter(UUID actorId, UUID subjectId, String action, String resourceType, String resourceId,
                              String outcome, Instant from, Instant to, String correlationId) {
    }

    public record VerificationResult(boolean valid, long eventsChecked, Long firstInvalidSequence, String message) {
    }

    public PageResponse<AuditEventView> search(UUID tenantId, AuditFilter f, int page, int size) {
        List<Object> args = new ArrayList<>();
        String where = where(tenantId, f, args);
        long total = jdbc.queryForObject("SELECT count(*) FROM audit.audit_event " + where, Long.class,
                args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<AuditEventView> items = jdbc.query("SELECT * FROM audit.audit_event " + where
                + " ORDER BY sequence_no DESC LIMIT ? OFFSET ?", MAPPER, pageArgs.toArray());
        return new PageResponse<>(items, page, size, total, (int) Math.ceil(total / (double) size));
    }

    public void exportCsv(UUID tenantId, AuditFilter f, Writer out) throws IOException {
        List<Object> args = new ArrayList<>();
        String where = where(tenantId, f, args);
        out.write(Csv.row(List.of("sequence", "occurred_at", "actor_id", "actor_type", "subject_id", "action",
                "resource_type", "resource_id", "outcome", "reason", "correlation_id", "client_ip", "details",
                "hash")));
        jdbc.query(con -> {
            var ps = con.prepareStatement("SELECT * FROM audit.audit_event " + where + " ORDER BY sequence_no");
            ps.setFetchSize(500);
            for (int i = 0; i < args.size(); i++) {
                ps.setObject(i + 1, args.get(i));
            }
            return ps;
        }, rs -> {
            AuditEventView e = MAPPER.mapRow(rs, 0);
            try {
                out.write(Csv.row(java.util.Arrays.asList(e.sequenceNo(), e.occurredAt(), e.actorId(), e.actorType(),
                        e.subjectId(), e.action(), e.resourceType(), e.resourceId(), e.outcome(), e.reason(),
                        e.correlationId(), e.clientIp(), Json.write(e.details()), e.hash())));
            } catch (IOException io) {
                throw new java.io.UncheckedIOException(io);
            }
        });
    }

    /** Recomputes every hash in the tenant chain (from the retention checkpoint) and reports the first break. */
    @SuppressWarnings("unchecked")
    public VerificationResult verify(UUID tenantId) {
        Map<String, Object> cp = jdbc.queryForList(
                "SELECT last_sequence, last_hash FROM audit.chain_checkpoint WHERE tenant_id = ?", tenantId).stream()
                .findFirst().orElse(null);
        final String[] prev = {cp == null ? AuditChain.GENESIS : (String) cp.get("last_hash")};
        final long[] expectedSeq = {cp == null ? 1 : ((Number) cp.get("last_sequence")).longValue() + 1};
        final long[] checked = {0};
        final Long[] broken = {null};
        final String[] msg = {null};
        jdbc.query(con -> {
            var ps = con.prepareStatement("SELECT * FROM audit.audit_event WHERE tenant_id = ? ORDER BY sequence_no");
            ps.setFetchSize(1000);
            ps.setObject(1, tenantId);
            return ps;
        }, rs -> {
            if (broken[0] != null) {
                return;
            }
            long seq = rs.getLong("sequence_no");
            Map<String, Object> details = Json.read(rs.getString("details"), Map.class);
            String recomputed = AuditChain.hash(new AuditChain.Fields(rs.getString("prev_hash"), seq, tenantId,
                    rs.getTimestamp("occurred_at").toInstant(), rs.getObject("actor_id", UUID.class),
                    rs.getString("actor_type"), rs.getObject("subject_id", UUID.class), rs.getString("action"),
                    rs.getString("resource_type"), rs.getString("resource_id"), rs.getString("outcome"),
                    rs.getString("reason"), rs.getString("correlation_id"), rs.getString("source"),
                    rs.getString("client_ip"), rs.getString("user_agent"), details));
            if (seq != expectedSeq[0]) {
                broken[0] = seq;
                msg[0] = "Sequence gap: expected " + expectedSeq[0] + " but found " + seq;
            } else if (!prev[0].equals(rs.getString("prev_hash"))) {
                broken[0] = seq;
                msg[0] = "Chain link broken at sequence " + seq;
            } else if (!recomputed.equals(rs.getString("hash"))) {
                broken[0] = seq;
                msg[0] = "Event content altered at sequence " + seq;
            }
            prev[0] = rs.getString("hash");
            expectedSeq[0] = seq + 1;
            checked[0]++;
        });
        return new VerificationResult(broken[0] == null, checked[0], broken[0],
                broken[0] == null ? "Audit chain intact" : msg[0]);
    }

    private static String where(UUID tenantId, AuditFilter f, List<Object> args) {
        StringBuilder sb = new StringBuilder("WHERE tenant_id = ?");
        args.add(tenantId);
        if (f.actorId() != null) {
            sb.append(" AND actor_id = ?");
            args.add(f.actorId());
        }
        if (f.subjectId() != null) {
            sb.append(" AND subject_id = ?");
            args.add(f.subjectId());
        }
        if (f.action() != null && !f.action().isBlank()) {
            sb.append(" AND action = ?");
            args.add(f.action());
        }
        if (f.resourceType() != null && !f.resourceType().isBlank()) {
            sb.append(" AND resource_type = ?");
            args.add(f.resourceType());
        }
        if (f.resourceId() != null && !f.resourceId().isBlank()) {
            sb.append(" AND resource_id = ?");
            args.add(f.resourceId());
        }
        if (f.outcome() != null && !f.outcome().isBlank()) {
            sb.append(" AND outcome = ?");
            args.add(f.outcome());
        }
        if (f.correlationId() != null && !f.correlationId().isBlank()) {
            sb.append(" AND correlation_id = ?");
            args.add(f.correlationId());
        }
        if (f.from() != null) {
            sb.append(" AND occurred_at >= ?");
            args.add(Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            sb.append(" AND occurred_at < ?");
            args.add(Timestamp.from(f.to()));
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static final RowMapper<AuditEventView> MAPPER = (ResultSet rs, int i) -> {
        return new AuditEventView(rs.getObject("id", UUID.class), rs.getLong("sequence_no"),
                    rs.getTimestamp("occurred_at").toInstant(), rs.getObject("actor_id", UUID.class),
                    rs.getString("actor_type"), rs.getObject("subject_id", UUID.class), rs.getString("action"),
                    rs.getString("resource_type"), rs.getString("resource_id"), rs.getString("outcome"),
                    rs.getString("reason"), rs.getString("correlation_id"), rs.getString("source"),
                    rs.getString("client_ip"), Json.read(rs.getString("details"), Map.class), rs.getString("hash"));
    };
}
