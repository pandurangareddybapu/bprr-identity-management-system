package tech.bprr.iam.lifecycle.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.lifecycle.internal.BirthrightRule;
import tech.bprr.iam.lifecycle.internal.Employment;
import tech.bprr.iam.lifecycle.internal.WorkforceService;
import tech.bprr.iam.lifecycle.internal.WorkforceService.WorkerData;
import tech.bprr.iam.organization.OrganizationDirectory;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/workforce")
class WorkforceController {

    record WorkerRequest(@NotBlank @Size(max = 64) String employeeNumber, @NotNull Employment.WorkerType workerType,
                         @NotBlank String username, String givenName, String familyName, String email, String phone,
                         UUID orgUnitId, UUID locationId, UUID jobRoleId, UUID managerIdentityId,
                         UUID sponsorIdentityId, @NotNull LocalDate startDate, LocalDate endDate) {
        WorkerData toData() {
            return new WorkerData(employeeNumber, workerType, username, givenName, familyName, email, phone,
                    orgUnitId, locationId, jobRoleId, managerIdentityId, sponsorIdentityId, startDate, endDate);
        }
    }

    record MoveRequest(Employment.WorkerType workerType, UUID orgUnitId, UUID locationId, UUID jobRoleId,
                       UUID managerIdentityId, UUID sponsorIdentityId, LocalDate startDate, LocalDate endDate) {
    }

    record TerminateRequest(LocalDate endDate, @NotBlank @Size(max = 500) String reason) {
    }

    record EmploymentResponse(UUID id, UUID identityId, String employeeNumber, String workerType, UUID orgUnitId,
                              UUID locationId, UUID jobRoleId, UUID managerIdentityId, UUID sponsorIdentityId,
                              LocalDate startDate, LocalDate endDate, String status, String hrSource) {
        static EmploymentResponse of(Employment e) {
            return new EmploymentResponse(e.getId(), e.getIdentityId(), e.getEmployeeNumber(),
                    e.getWorkerType().name(), e.getOrgUnitId(), e.getLocationId(), e.getJobRoleId(),
                    e.getManagerIdentityId(), e.getSponsorIdentityId(), e.getStartDate(), e.getEndDate(),
                    e.getStatus().name(), e.getHrSource());
        }
    }

    /** HR feed record referencing organisation data by business codes. */
    record HrRecord(@NotBlank String employeeNumber, @NotNull Employment.WorkerType workerType,
                    @NotBlank String username, String givenName, String familyName, String email, String phone,
                    String orgUnitCode, String locationCode, String jobRoleCode, String managerEmployeeNumber,
                    String sponsorEmployeeNumber, @NotNull LocalDate startDate, LocalDate endDate) {
    }

    record HrBatch(@NotBlank @Size(max = 64) String source, @NotEmpty @Size(max = 5000) List<@Valid HrRecord> records) {
    }

    record RuleRequest(@NotBlank String name, Employment.WorkerType workerType, UUID orgUnitId,
                       boolean includeSubUnits, UUID jobRoleId, UUID locationId, @NotNull UUID roleId) {
    }

    private final WorkforceService workforce;
    private final OrganizationDirectory organization;
    private final IdentityDirectory identities;
    private final TransactionTemplate recordTx;

    WorkforceController(WorkforceService workforce, OrganizationDirectory organization, IdentityDirectory identities,
                        PlatformTransactionManager tm) {
        this.workforce = workforce;
        this.organization = organization;
        this.identities = identities;
        this.recordTx = new TransactionTemplate(tm);
        this.recordTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @GetMapping("/engagements")
    @PreAuthorize("hasAuthority('identity:read')")
    PageResponse<EmploymentResponse> list(@RequestParam(required = false) Employment.Status status,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(workforce.list(status, Pagination.of(page, size, Sort.by("employeeNumber"))),
                EmploymentResponse::of);
    }

    @GetMapping("/engagements/{identityId}")
    @PreAuthorize("hasAuthority('identity:read') or @authz.isSelf(#identityId)")
    EmploymentResponse get(@PathVariable UUID identityId) {
        return workforce.ofIdentity(identityId).map(EmploymentResponse::of)
                .orElseThrow(() -> ApiException.notFound("Employment", identityId));
    }

    @GetMapping("/engagements/{identityId}/history")
    @PreAuthorize("hasAuthority('identity:read')")
    List<Map<String, Object>> history(@PathVariable UUID identityId) {
        return workforce.history(identityId);
    }

    @PostMapping("/joiners")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('workforce:manage')")
    EmploymentResponse hire(@Valid @RequestBody WorkerRequest r) {
        return EmploymentResponse.of(workforce.hire(r.toData(), "manual"));
    }

    @PatchMapping("/engagements/{identityId}")
    @PreAuthorize("hasAuthority('workforce:manage')")
    EmploymentResponse move(@PathVariable UUID identityId, @Valid @RequestBody MoveRequest r) {
        Employment current = workforce.ofIdentity(identityId).orElseThrow(() -> ApiException.notFound("Employment",
                identityId));
        return EmploymentResponse.of(workforce.update(identityId, new WorkerData(current.getEmployeeNumber(),
                r.workerType(), null, null, null, null, null, r.orgUnitId(), r.locationId(), r.jobRoleId(),
                r.managerIdentityId(), r.sponsorIdentityId(), r.startDate(), r.endDate())));
    }

    @PostMapping("/engagements/{identityId}/terminate")
    @PreAuthorize("hasAuthority('workforce:manage')")
    EmploymentResponse terminate(@PathVariable UUID identityId, @Valid @RequestBody TerminateRequest r) {
        return EmploymentResponse.of(workforce.terminate(identityId, r.endDate(), r.reason()));
    }

    /** Authoritative HR source feed. Records are processed independently and idempotently. */
    @PostMapping("/hr-feed")
    @PreAuthorize("hasAuthority('workforce:hr-ingest')")
    Map<String, Object> ingest(@Valid @RequestBody HrBatch batch) {
        Map<String, Integer> counts = new HashMap<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        List<HrRecord> pending = new ArrayList<>(batch.records());
        // Up to three passes so managers appearing later in the same batch resolve.
        for (int pass = 0; pass < 3 && !pending.isEmpty(); pass++) {
            List<HrRecord> deferred = new ArrayList<>();
            for (HrRecord rec : pending) {
                try {
                    Map<String, Object> result = recordTx.execute(s -> workforce.ingestOne(resolve(rec),
                            batch.source()));
                    counts.merge((String) result.get("result"), 1, Integer::sum);
                } catch (UnresolvedManager e) {
                    deferred.add(rec);
                } catch (ApiException e) {
                    errors.add(Map.of("employeeNumber", rec.employeeNumber(), "code", e.code(), "message",
                            e.getMessage()));
                }
            }
            pending = deferred;
        }
        pending.forEach(rec -> errors.add(Map.of("employeeNumber", rec.employeeNumber(), "code",
                "unresolved_reference", "message", "Manager or sponsor employee number not found")));
        return Map.of("source", batch.source(), "received", batch.records().size(), "results", counts,
                "errors", errors);
    }

    private static final class UnresolvedManager extends RuntimeException {
        UnresolvedManager() {
            super(null, null, false, false);
        }
    }

    private WorkerData resolve(HrRecord r) {
        UUID org = r.orgUnitCode() == null ? null : organization.unitByCode(r.orgUnitCode())
                .orElseThrow(() -> ApiException.badRequest("unknown_org_unit", "Unknown org unit " + r.orgUnitCode()));
        UUID loc = r.locationCode() == null ? null : organization.locationByCode(r.locationCode())
                .orElseThrow(() -> ApiException.badRequest("unknown_location", "Unknown location " + r.locationCode()));
        UUID job = r.jobRoleCode() == null ? null : organization.jobRoleByCode(r.jobRoleCode())
                .orElseThrow(() -> ApiException.badRequest("unknown_job_role", "Unknown job role " + r.jobRoleCode()));
        UUID manager = byEmployeeNumber(r.managerEmployeeNumber());
        UUID sponsor = byEmployeeNumber(r.sponsorEmployeeNumber());
        return new WorkerData(r.employeeNumber(), r.workerType(), r.username(), r.givenName(), r.familyName(),
                r.email(), r.phone(), org, loc, job, manager, sponsor, r.startDate(), r.endDate());
    }

    private UUID byEmployeeNumber(String number) {
        if (number == null || number.isBlank()) {
            return null;
        }
        return identities.findByIdentifier("EMPLOYEE_NUMBER", number).map(i -> i.id())
                .orElseThrow(UnresolvedManager::new);
    }

    @GetMapping("/birthright-rules")
    @PreAuthorize("hasAuthority('role:read')")
    List<BirthrightRule> rules() {
        return workforce.rules();
    }

    @PostMapping("/birthright-rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('role:manage') and hasAuthority('workforce:manage')")
    BirthrightRule createRule(@Valid @RequestBody RuleRequest r) {
        return workforce.createRule(r.name(), r.workerType(), r.orgUnitId(), r.includeSubUnits(), r.jobRoleId(),
                r.locationId(), r.roleId());
    }

    @PutMapping("/birthright-rules/{id}/active")
    @PreAuthorize("hasAuthority('role:manage') and hasAuthority('workforce:manage')")
    BirthrightRule toggle(@PathVariable UUID id, @RequestParam boolean value) {
        return workforce.setRuleActive(id, value);
    }

    @PostMapping("/birthright-rules/reapply")
    @PreAuthorize("hasAuthority('role:manage') and hasAuthority('workforce:manage')")
    Map<String, Integer> reapply() {
        return Map.of("engagementsEvaluated", workforce.reapplyAllBirthright());
    }
}
