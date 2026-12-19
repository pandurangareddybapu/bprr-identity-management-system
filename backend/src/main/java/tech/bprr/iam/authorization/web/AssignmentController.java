package tech.bprr.iam.authorization.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSummary;
import tech.bprr.iam.authorization.AuthorizationService.EffectiveAccess;
import tech.bprr.iam.authorization.AuthorizationService.SodViolation;
import tech.bprr.iam.authorization.internal.AssignmentService;
import tech.bprr.iam.authorization.internal.JitEligibility;
import tech.bprr.iam.authorization.internal.JitService;
import tech.bprr.iam.authorization.internal.PolicyDocument;
import tech.bprr.iam.authorization.internal.PolicyService;
import tech.bprr.iam.authorization.internal.PolicyService.Decision;
import tech.bprr.iam.authorization.internal.PolicyService.DecisionRequest;
import tech.bprr.iam.authorization.internal.SodException;
import tech.bprr.iam.authorization.internal.SodRule;
import tech.bprr.iam.authorization.internal.SodService;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;

@RestController
@RequestMapping("/api/v1")
class AssignmentController {

    record AssignRequest(@NotNull UUID roleId, Instant validFrom, Instant validUntil, UUID scopeOrgUnitId,
                         @NotBlank @Size(max = 1000) String justification, boolean allowMitigatedSod) {
    }

    record RevokeRequest(@NotBlank @Size(max = 500) String reason) {
    }

    record SodCheckRequest(@NotNull UUID identityId, @NotEmpty List<UUID> roleIds) {
    }

    record SodRuleRequest(@NotBlank String name, String description, @NotNull UUID roleAId, @NotNull UUID roleBId,
                          @NotBlank String severity, boolean mitigationAllowed) {
    }

    record SodExceptionRequest(@NotNull UUID identityId, @NotNull UUID ruleId,
                               @NotBlank @Size(max = 1000) String justification, @NotNull Instant expiresAt) {
    }

    record EligibilityRequest(@NotNull UUID identityId, @NotNull UUID roleId, @Min(15) @Max(1440) int maxMinutes,
                              Instant validUntil) {
    }

    record ActivateRequest(@NotNull UUID roleId, @Min(1) @Max(1440) int minutes,
                           @NotBlank @Size(max = 1000) String justification) {
    }

    record PolicyRequest(@NotNull Map<String, Object> content, @Size(max = 1000) String changeNote) {
    }

    record PolicyTestRequest(@NotEmpty List<DecisionRequest> samples) {
    }

    record PolicyResponse(UUID id, String name, int version, String status, Map<String, Object> content,
                          String changeNote, UUID createdBy, Instant createdAt, Instant activatedAt,
                          UUID activatedBy) {
        static PolicyResponse of(PolicyDocument d) {
            return new PolicyResponse(d.getId(), d.getName(), d.getDocVersion(), d.getStatus().name(),
                    d.getContent(), d.getChangeNote(), d.getCreatedBy(), d.getCreatedAt(), d.getActivatedAt(),
                    d.getActivatedBy());
        }
    }

    private final AssignmentService assignments;
    private final SodService sod;
    private final PolicyService policies;
    private final JitService jit;

    AssignmentController(AssignmentService assignments, SodService sod, PolicyService policies, JitService jit) {
        this.assignments = assignments;
        this.sod = sod;
        this.policies = policies;
        this.jit = jit;
    }

    // ---- assignments

    @GetMapping("/identities/{id}/assignments")
    @PreAuthorize("hasAuthority('role:read') or @authz.isSelf(#id)")
    List<AssignmentSummary> assignments(@PathVariable UUID id,
                                        @RequestParam(defaultValue = "false") boolean includeHistory) {
        return includeHistory ? assignments.history(id) : assignments.activeAssignments(id);
    }

    @GetMapping("/identities/{id}/effective-access")
    @PreAuthorize("hasAuthority('role:read') or @authz.isSelf(#id)")
    EffectiveAccess effective(@PathVariable UUID id) {
        return assignments.effectiveAccess(id);
    }

    @PostMapping("/identities/{id}/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canOnIdentity('role:assign', #id) and !@authz.isSelf(#id)")
    AssignmentSummary assign(@PathVariable UUID id, @Valid @RequestBody AssignRequest r) {
        return assignments.assign(new AssignCommand(id, r.roleId(), r.validFrom(), r.validUntil(),
                AssignmentSource.MANUAL, null, r.scopeOrgUnitId(), r.justification(), r.allowMitigatedSod()));
    }

    @DeleteMapping("/assignments/{assignmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('role:assign')")
    void revoke(@PathVariable UUID assignmentId, @Valid @RequestBody RevokeRequest r) {
        assignments.revoke(assignmentId, r.reason(), AssignmentSource.MANUAL);
    }

    @GetMapping("/me/access")
    EffectiveAccess myAccess() {
        return assignments.effectiveAccess(Actors.requireIdentity());
    }

    // ---- separation of duties

    @PostMapping("/sod/check")
    @PreAuthorize("hasAuthority('role:read')")
    List<SodViolation> check(@Valid @RequestBody SodCheckRequest r) {
        return assignments.checkSod(r.identityId(), r.roleIds());
    }

    @GetMapping("/sod/rules")
    @PreAuthorize("hasAuthority('role:read')")
    List<SodRule> rules() {
        return sod.list();
    }

    @PostMapping("/sod/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('role:manage')")
    SodRule createRule(@Valid @RequestBody SodRuleRequest r) {
        return sod.create(r.name(), r.description(), r.roleAId(), r.roleBId(), r.severity(), r.mitigationAllowed());
    }

    @PatchMapping("/sod/rules/{id}")
    @PreAuthorize("hasAuthority('role:manage')")
    SodRule toggle(@PathVariable UUID id, @RequestParam boolean active) {
        return sod.setActive(id, active);
    }

    @PostMapping("/sod/exceptions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('policy:manage')")
    SodException exception(@Valid @RequestBody SodExceptionRequest r) {
        return sod.grantException(r.identityId(), r.ruleId(), r.justification(), r.expiresAt());
    }

    // ---- JIT

    @GetMapping("/jit/eligibilities")
    List<JitEligibility> myEligibilities() {
        return jit.eligibilitiesOf(Actors.requireIdentity());
    }

    @PostMapping("/jit/eligibilities")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('role:assign')")
    JitEligibility grantEligibility(@Valid @RequestBody EligibilityRequest r) {
        return jit.grantEligibility(r.identityId(), r.roleId(), r.maxMinutes(), r.validUntil());
    }

    @DeleteMapping("/jit/eligibilities/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('role:assign')")
    void removeEligibility(@PathVariable UUID id) {
        jit.removeEligibility(id);
    }

    @PostMapping("/jit/activations")
    @ResponseStatus(HttpStatus.CREATED)
    AssignmentSummary activate(@Valid @RequestBody ActivateRequest r) {
        return jit.activate(r.roleId(), r.minutes(), r.justification());
    }

    // ---- policy decision point and policies

    @PostMapping("/authz/decisions")
    @PreAuthorize("hasAuthority('authz:decide')")
    Decision decide(@Valid @RequestBody DecisionRequest r) {
        if (r.subjectId() == null || r.action() == null || r.resourceType() == null) {
            throw ApiException.badRequest("invalid_request", "subjectId, action and resourceType are required");
        }
        return policies.decide(r);
    }

    @GetMapping("/authz/policies")
    @PreAuthorize("hasAuthority('policy:manage')")
    List<PolicyResponse> policies() {
        return policies.versions(PolicyService.ABAC_POLICY).stream().map(PolicyResponse::of).toList();
    }

    @PostMapping("/authz/policies")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('policy:manage')")
    PolicyResponse draft(@Valid @RequestBody PolicyRequest r) {
        return PolicyResponse.of(policies.createDraft(r.content(), r.changeNote()));
    }

    @PatchMapping("/authz/policies/{id}")
    @PreAuthorize("hasAuthority('policy:manage')")
    PolicyResponse updateDraft(@PathVariable UUID id, @Valid @RequestBody PolicyRequest r) {
        return PolicyResponse.of(policies.updateDraft(id, r.content(), r.changeNote()));
    }

    @PostMapping("/authz/policies/{id}/test")
    @PreAuthorize("hasAuthority('policy:manage')")
    List<Decision> test(@PathVariable UUID id, @Valid @RequestBody PolicyTestRequest r) {
        return policies.test(id, r.samples());
    }

    @PostMapping("/authz/policies/{id}/activate")
    @PreAuthorize("hasAuthority('policy:manage')")
    PolicyResponse activatePolicy(@PathVariable UUID id) {
        return PolicyResponse.of(policies.activate(id));
    }
}
