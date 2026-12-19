package tech.bprr.iam.risk.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.risk.internal.RiskAlert;
import tech.bprr.iam.risk.internal.RiskEngine;
import tech.bprr.iam.risk.internal.RiskEngine.RiskScore;
import tech.bprr.iam.risk.internal.RiskAlertQueries;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/risk")
@PreAuthorize("hasAuthority('risk:manage')")
class RiskController {

    record OverrideRequest(@NotBlank String level, @NotBlank @Size(max = 1000) String reason,
                           @NotNull Instant until) {
    }

    record AlertUpdate(RiskAlert.Status status, UUID assigneeId, @Size(max = 2000) String note) {
    }

    record AlertResponse(UUID id, UUID identityId, String severity, String title, String status, UUID assigneeId,
                         List<Map<String, Object>> notes, Instant createdAt, Instant resolvedAt) {
        static AlertResponse of(RiskAlert a) {
            return new AlertResponse(a.getId(), a.getIdentityId(), a.getSeverity(), a.getTitle(), a.getStatus().name(),
                    a.getAssigneeId(), a.getNotes(), a.getCreatedAt(), a.getResolvedAt());
        }
    }

    private final RiskEngine engine;
    private final RiskAlertQueries alerts;
    private final AuditLog audit;

    RiskController(RiskEngine engine, RiskAlertQueries alerts, AuditLog audit) {
        this.engine = engine;
        this.alerts = alerts;
        this.audit = audit;
    }

    @GetMapping("/identities/{id}")
    RiskScore score(@PathVariable UUID id) {
        return engine.get(id).orElseGet(() -> engine.recompute(id));
    }

    @PostMapping("/identities/{id}/recompute")
    @Transactional
    RiskScore recompute(@PathVariable UUID id) {
        return engine.recompute(id);
    }

    @PostMapping("/identities/{id}/override")
    RiskScore override(@PathVariable UUID id, @Valid @RequestBody OverrideRequest r) {
        return engine.override(id, r.level(), r.reason(), r.until());
    }

    /** Investigation timeline: risk signals and authentication events. */
    @GetMapping("/identities/{id}/timeline")
    List<Map<String, Object>> timeline(@PathVariable UUID id) {
        return engine.timeline(id);
    }

    @GetMapping("/alerts")
    PageResponse<AlertResponse> list(@RequestParam(required = false) RiskAlert.Status status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(alerts.list(status, Pagination.of(page, size, Sort.by(Sort.Direction.DESC,
                "createdAt"))), AlertResponse::of);
    }

    @PatchMapping("/alerts/{id}")
    @Transactional
    AlertResponse update(@PathVariable UUID id, @Valid @RequestBody AlertUpdate r) {
        RiskAlert a = alerts.update(id, r.status(), r.assigneeId(), r.note(), Actors.requireIdentity());
        audit.record(AuditEntry.of("risk.alert_updated", "risk_alert", id).subject(a.getIdentityId())
                .detail("status", r.status()).build());
        return AlertResponse.of(a);
    }
}
