package tech.bprr.iam.audit.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.audit.internal.AuditQueryService;
import tech.bprr.iam.audit.internal.AuditQueryService.AuditEventView;
import tech.bprr.iam.audit.internal.AuditQueryService.AuditFilter;
import tech.bprr.iam.audit.internal.AuditQueryService.VerificationResult;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/audit")
class AuditController {

    private final AuditQueryService queries;
    private final AuditLog audit;

    AuditController(AuditQueryService queries, AuditLog audit) {
        this.queries = queries;
        this.audit = audit;
    }

    @GetMapping("/events")
    @PreAuthorize("hasAuthority('audit:read')")
    PageResponse<AuditEventView> search(@RequestParam(required = false) UUID actorId,
                                        @RequestParam(required = false) UUID subjectId,
                                        @RequestParam(required = false) String action,
                                        @RequestParam(required = false) String resourceType,
                                        @RequestParam(required = false) String resourceId,
                                        @RequestParam(required = false) String outcome,
                                        @RequestParam(required = false) String correlationId,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
        int bounded = Pagination.of(page, size, org.springframework.data.domain.Sort.unsorted()).getPageSize();
        return queries.search(TenantContext.require(), new AuditFilter(actorId, subjectId, action, resourceType,
                resourceId, outcome, from, to, correlationId), Math.max(page, 0), bounded);
    }

    @GetMapping("/events/export")
    @PreAuthorize("hasAuthority('audit:export')")
    @Transactional
    public void export(@RequestParam(required = false) String action,
                       @RequestParam(required = false) UUID subjectId,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                       HttpServletResponse response) throws IOException {
        audit.record(AuditEntry.of("audit.exported", "audit_log", null).detail("action", action)
                .detail("from", from).detail("to", to).build());
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"audit-export.csv\"");
        Writer w = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        queries.exportCsv(TenantContext.require(), new AuditFilter(null, subjectId, action, null, null, null, from,
                to, null), w);
        w.flush();
    }

    @PostMapping("/verify")
    @PreAuthorize("hasAuthority('audit:read')")
    VerificationResult verify() {
        return queries.verify(TenantContext.require());
    }
}
