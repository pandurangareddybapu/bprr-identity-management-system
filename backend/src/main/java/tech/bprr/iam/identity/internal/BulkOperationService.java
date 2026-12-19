package tech.bprr.iam.identity.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;

/**
 * Bulk import and bulk lifecycle changes. Each row runs in its own transaction so one bad row never rolls back
 * the batch; results are recorded on a job record.
 */
@Service
public class BulkOperationService {

    public static final int MAX_ROWS = 10_000;
    static final List<String> COLUMNS = List.of("type", "username", "givenName", "familyName", "displayName",
            "email", "phone", "employeeNumber", "locale", "timezone", "status");

    public record BulkResult(UUID jobId, int total, int succeeded, int failed, List<Map<String, Object>> errors) {
    }

    private final IdentityService identities;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate rowTx;

    BulkOperationService(IdentityService identities, JdbcTemplate jdbc, PlatformTransactionManager tm) {
        this.identities = identities;
        this.jdbc = jdbc;
        this.rowTx = new TransactionTemplate(tm);
        this.rowTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public BulkResult importCsv(Reader csv) throws IOException {
        List<List<String>> rows = parse(csv);
        if (rows.isEmpty()) {
            throw ApiException.badRequest("empty_file", "CSV file has no header row");
        }
        List<String> header = rows.getFirst().stream().map(String::trim).toList();
        if (!header.contains("type") || !header.contains("username")) {
            throw ApiException.badRequest("invalid_header", "CSV header must include type and username; allowed: "
                    + COLUMNS);
        }
        if (rows.size() - 1 > MAX_ROWS) {
            throw ApiException.badRequest("too_many_rows", "At most " + MAX_ROWS + " rows per import");
        }
        List<Map<String, Object>> errors = new ArrayList<>();
        int ok = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.stream().allMatch(String::isBlank)) {
                continue;
            }
            Map<String, String> v = new HashMap<>();
            for (int c = 0; c < header.size() && c < row.size(); c++) {
                String cell = row.get(c).trim();
                v.put(header.get(c), cell.isEmpty() ? null : cell);
            }
            final int line = r + 1;
            try {
                rowTx.executeWithoutResult(s -> {
                    Map<String, String> extra = new HashMap<>();
                    if (v.get("employeeNumber") != null) {
                        extra.put("EMPLOYEE_NUMBER", v.get("employeeNumber"));
                    }
                    identities.create(new CreateIdentity(IdentityType.valueOf(v.get("type").toUpperCase(Locale.ROOT)),
                            v.get("username"), v.get("givenName"), v.get("familyName"), v.get("displayName"),
                            v.get("email"), v.get("phone"), v.get("locale"), v.get("timezone"),
                            v.get("status") == null ? LifecycleStatus.PENDING
                                    : LifecycleStatus.valueOf(v.get("status").toUpperCase(Locale.ROOT)),
                            Map.of("source", "bulk_import"), extra));
                });
                ok++;
            } catch (ApiException e) {
                errors.add(Map.of("line", line, "code", e.code(), "message", e.getMessage()));
            } catch (IllegalArgumentException | NullPointerException e) {
                errors.add(Map.of("line", line, "code", "invalid_row", "message",
                        "Invalid or missing type/status value"));
            } catch (RuntimeException e) {
                errors.add(Map.of("line", line, "code", "row_failed", "message", "Row could not be imported"));
            }
        }
        return recordJob("IMPORT", ok + errors.size(), ok, errors);
    }

    public BulkResult changeStatus(List<UUID> ids, LifecycleStatus target, String reason) {
        if (ids.size() > 1000) {
            throw ApiException.badRequest("too_many_ids", "At most 1000 identities per bulk operation");
        }
        List<Map<String, Object>> errors = new ArrayList<>();
        int ok = 0;
        for (UUID id : ids) {
            try {
                rowTx.executeWithoutResult(s -> identities.changeStatus(id, target, reason));
                ok++;
            } catch (ApiException e) {
                errors.add(Map.of("identityId", id, "code", e.code(), "message", e.getMessage()));
            }
        }
        return recordJob("STATUS_" + target, ids.size(), ok, errors);
    }

    private BulkResult recordJob(String type, int total, int ok, List<Map<String, Object>> errors) {
        UUID jobId = Ids.newId();
        List<Map<String, Object>> stored = errors.size() > 500 ? errors.subList(0, 500) : errors;
        rowTx.executeWithoutResult(s -> jdbc.update("""
                INSERT INTO identity.bulk_job (id, tenant_id, job_type, status, total_rows, succeeded, failed, errors,
                    version, created_at, created_by, updated_at, updated_by)
                VALUES (?,?,?,?,?,?,?,?::jsonb,0,now(),?,now(),?)""", jobId, TenantContext.require(), type,
                errors.isEmpty() ? "COMPLETED" : "COMPLETED_WITH_ERRORS", total, ok, errors.size(),
                Json.write(stored), Actors.actorIdOrSystem(), Actors.actorIdOrSystem()));
        return new BulkResult(jobId, total, ok, errors.size(), stored);
    }

    /** Minimal RFC 4180 parser (quoted fields, escaped quotes, CRLF). */
    static List<List<String>> parse(Reader reader) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        BufferedReader in = new BufferedReader(reader);
        int ch;
        long chars = 0;
        while ((ch = in.read()) != -1) {
            if (++chars > 20_000_000) {
                throw ApiException.badRequest("file_too_large", "CSV exceeds 20 MB");
            }
            char c = (char) ch;
            if (quoted) {
                if (c == '"') {
                    in.mark(1);
                    int next = in.read();
                    if (next == '"') {
                        cell.append('"');
                    } else {
                        quoted = false;
                        if (next != -1) {
                            in.reset();
                        }
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r') {
                    in.mark(1);
                    if (in.read() != '\n') {
                        in.reset();
                    }
                }
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }
}
