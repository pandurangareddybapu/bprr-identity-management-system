package tech.bprr.iam.lifecycle.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.lifecycle.LifecycleEvents.Joiner;
import tech.bprr.iam.lifecycle.LifecycleEvents.Leaver;
import tech.bprr.iam.lifecycle.LifecycleEvents.Mover;
import tech.bprr.iam.organization.OrganizationDirectory;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;

/** Joiner / mover / leaver orchestration for workforce identities. */
@Service
@Transactional
public class WorkforceService {

    public record WorkerData(String employeeNumber, Employment.WorkerType workerType, String username,
                             String givenName, String familyName, String email, String phone, UUID orgUnitId,
                             UUID locationId, UUID jobRoleId, UUID managerIdentityId, UUID sponsorIdentityId,
                             LocalDate startDate, LocalDate endDate) {
    }

    private final EmploymentRepository employments;
    private final BirthrightRuleRepository rules;
    private final IdentityDirectory identities;
    private final OrganizationDirectory organization;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final JdbcTemplate jdbc;

    WorkforceService(EmploymentRepository employments, BirthrightRuleRepository rules, IdentityDirectory identities,
                     OrganizationDirectory organization, AuthorizationService authorization, AuditLog audit,
                     ApplicationEventPublisher events, JdbcTemplate jdbc) {
        this.employments = employments;
        this.rules = rules;
        this.identities = identities;
        this.organization = organization;
        this.authorization = authorization;
        this.audit = audit;
        this.events = events;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page<Employment> list(Employment.Status status, Pageable pageable) {
        return status == null ? employments.findAll(pageable) : employments.findByStatus(status, pageable);
    }

    @Transactional(readOnly = true)
    public Optional<Employment> ofIdentity(UUID identityId) {
        return employments.findByIdentityId(identityId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(UUID identityId) {
        return jdbc.queryForList("""
                SELECT event_type, effective_on, details::text AS details, created_at, created_by
                FROM lifecycle.lifecycle_event WHERE tenant_id = ? AND identity_id = ? ORDER BY created_at DESC""",
                TenantContext.require(), identityId);
    }

    /** Joiner: creates (or reuses) the identity and its engagement. */
    public Employment hire(WorkerData w, String hrSource) {
        validate(w);
        if (employments.findByEmployeeNumber(w.employeeNumber()).isPresent()) {
            throw ApiException.conflict("employee_exists", "Employee number already registered");
        }
        IdentityType type = switch (w.workerType()) {
            case EMPLOYEE, INTERN -> IdentityType.EMPLOYEE;
            case CONTRACTOR -> IdentityType.CONTRACTOR;
            case VENDOR -> IdentityType.VENDOR;
            case GUEST -> IdentityType.GUEST;
        };
        IdentitySummary identity = identities.findByIdentifier("EMPLOYEE_NUMBER", w.employeeNumber())
                .orElseGet(() -> identities.create(new CreateIdentity(type, w.username(), w.givenName(),
                        w.familyName(), null, w.email(), w.phone(), null, null,
                        w.startDate().isAfter(LocalDate.now()) ? LifecycleStatus.PENDING : LifecycleStatus.ACTIVE,
                        Map.of("source", hrSource == null ? "manual" : hrSource),
                        Map.of("EMPLOYEE_NUMBER", w.employeeNumber()))));
        if (employments.findByIdentityId(identity.id()).isPresent()) {
            throw ApiException.conflict("employment_exists", "Identity already has an engagement");
        }
        Employment e = new Employment(identity.id(), w.employeeNumber(), w.workerType(), w.startDate(), hrSource);
        e.assign(w.orgUnitId(), w.locationId(), w.jobRoleId(), w.managerIdentityId(), w.sponsorIdentityId());
        e.setEndDate(w.endDate());
        e.setHrRecordHash(hash(w));
        employments.save(e);
        if (w.managerIdentityId() != null) {
            identities.setManager(identity.id(), w.managerIdentityId());
        }
        logEvent(identity.id(), "JOINER", w.startDate(), Map.of("workerType", w.workerType().name(),
                "employeeNumber", w.employeeNumber()));
        audit.record(AuditEntry.of("lifecycle.joiner", "employment", e.getId()).subject(identity.id())
                .detail("workerType", w.workerType()).detail("startDate", w.startDate())
                .detail("orgUnitId", w.orgUnitId()).build());
        events.publishEvent(new Joiner(TenantContext.require(), identity.id(), w.workerType().name(), w.startDate(),
                w.managerIdentityId()));
        if (e.getStatus() == Employment.Status.ACTIVE) {
            applyBirthright(e);
        }
        return e;
    }

    /** Mover: org unit, job, location, manager, sponsor or end-date changes. */
    public Employment update(UUID identityId, WorkerData w) {
        Employment e = load(identityId);
        if (e.getStatus() == Employment.Status.TERMINATED) {
            throw ApiException.rule("terminated", "Engagement has ended; rehire instead");
        }
        validateReferences(w);
        Set<String> changes = new LinkedHashSet<>();
        if (!Objects.equals(e.getOrgUnitId(), w.orgUnitId())) changes.add("orgUnit");
        if (!Objects.equals(e.getLocationId(), w.locationId())) changes.add("location");
        if (!Objects.equals(e.getJobRoleId(), w.jobRoleId())) changes.add("jobRole");
        if (!Objects.equals(e.getManagerIdentityId(), w.managerIdentityId())) changes.add("manager");
        if (!Objects.equals(e.getSponsorIdentityId(), w.sponsorIdentityId())) changes.add("sponsor");
        if (!Objects.equals(e.getEndDate(), w.endDate())) changes.add("endDate");
        if (w.workerType() != null && w.workerType() != e.getWorkerType()) changes.add("workerType");
        if (w.startDate() != null && !w.startDate().equals(e.getStartDate()) && e.getStatus() == Employment.Status.PRE_HIRE) {
            changes.add("startDate");
            e.setStartDate(w.startDate());
        }
        if (changes.isEmpty()) {
            return e;
        }
        UUID previousManager = e.getManagerIdentityId();
        if (w.workerType() != null) {
            e.setWorkerType(w.workerType());
        }
        requireSponsorAndEnd(e.getWorkerType(), w.sponsorIdentityId(), w.endDate());
        e.assign(w.orgUnitId(), w.locationId(), w.jobRoleId(), w.managerIdentityId(), w.sponsorIdentityId());
        e.setEndDate(w.endDate());
        e.setHrRecordHash(hash(w));
        if (changes.contains("manager")) {
            identities.setManager(identityId, w.managerIdentityId());
        }
        logEvent(identityId, "MOVER", LocalDate.now(), Map.of("changes", changes));
        audit.record(AuditEntry.of("lifecycle.mover", "employment", e.getId()).subject(identityId)
                .detail("changes", changes).change("manager", previousManager, w.managerIdentityId()).build());
        events.publishEvent(new Mover(TenantContext.require(), identityId, changes, previousManager,
                w.managerIdentityId()));
        if (e.getStatus() == Employment.Status.ACTIVE) {
            applyBirthright(e);
        }
        return e;
    }

    /** Leaver: immediate (endDate today or past) or scheduled termination. */
    public Employment terminate(UUID identityId, LocalDate endDate, String reason) {
        Employment e = load(identityId);
        if (e.getStatus() == Employment.Status.TERMINATED) {
            throw ApiException.rule("terminated", "Engagement already ended");
        }
        LocalDate effective = endDate == null ? LocalDate.now() : endDate;
        if (effective.isBefore(e.getStartDate())) {
            throw ApiException.badRequest("invalid_end_date", "End date precedes start date");
        }
        e.setEndDate(effective);
        if (!effective.isAfter(LocalDate.now())) {
            completeTermination(e, reason);
        } else {
            audit.record(AuditEntry.of("lifecycle.leaver_scheduled", "employment", e.getId()).subject(identityId)
                    .detail("endDate", effective).reason(reason).build());
        }
        return e;
    }

    void completeTermination(Employment e, String reason) {
        e.setStatus(Employment.Status.TERMINATED);
        identities.find(e.getIdentityId()).filter(i -> i.status() != LifecycleStatus.TERMINATED
                && i.status() != LifecycleStatus.MERGED).ifPresent(i -> identities.changeStatus(i.id(),
                LifecycleStatus.TERMINATED, reason == null ? "engagement ended" : reason));
        logEvent(e.getIdentityId(), "LEAVER", e.getEndDate(), Map.of("reason", reason == null ? "" : reason));
        audit.record(AuditEntry.of("lifecycle.leaver", "employment", e.getId()).subject(e.getIdentityId())
                .detail("endDate", e.getEndDate()).reason(reason).build());
        events.publishEvent(new Leaver(TenantContext.require(), e.getIdentityId(), e.getEndDate(),
                e.getManagerIdentityId()));
        // Reassign direct reports to the leaver's manager so approvals keep working.
        for (Employment report : employments.findByManagerIdentityId(e.getIdentityId())) {
            if (report.getStatus() != Employment.Status.TERMINATED) {
                report.assign(report.getOrgUnitId(), report.getLocationId(), report.getJobRoleId(),
                        e.getManagerIdentityId(), report.getSponsorIdentityId());
                identities.setManager(report.getIdentityId(), e.getManagerIdentityId());
            }
        }
    }

    void activate(Employment e) {
        e.setStatus(Employment.Status.ACTIVE);
        identities.find(e.getIdentityId()).filter(i -> i.status() == LifecycleStatus.PENDING
                || i.status() == LifecycleStatus.INVITED).ifPresent(i -> identities.changeStatus(i.id(),
                LifecycleStatus.ACTIVE, "start date reached"));
        logEvent(e.getIdentityId(), "START", e.getStartDate(), Map.of());
        applyBirthright(e);
    }

    /** Re-evaluates birthright rules for one engagement. */
    public Set<UUID> applyBirthright(Employment e) {
        List<UUID> path = e.getOrgUnitId() == null ? List.of() : organization.pathOf(e.getOrgUnitId());
        Set<UUID> desired = rules.findByActiveTrue().stream().filter(r -> r.matches(e, path))
                .map(BirthrightRule::getRoleId).collect(Collectors.toSet());
        authorization.reconcile(e.getIdentityId(), AssignmentSource.BIRTHRIGHT, desired, "birthright");
        return desired;
    }

    // ---------------------------------------------------------------- birthright rules

    @Transactional(readOnly = true)
    public List<BirthrightRule> rules() {
        return rules.findAll();
    }

    public BirthrightRule createRule(String name, Employment.WorkerType workerType, UUID orgUnitId,
                                     boolean includeSubUnits, UUID jobRoleId, UUID locationId, UUID roleId) {
        if (rules.existsByName(name)) {
            throw ApiException.conflict("rule_exists", "Rule name already in use");
        }
        var role = authorization.findRole(roleId).orElseThrow(() -> ApiException.badRequest("unknown_role",
                "Role not found"));
        if (role.privileged()) {
            throw ApiException.rule("privileged_birthright", "Privileged roles cannot be birthright access");
        }
        if (workerType == null && orgUnitId == null && jobRoleId == null && locationId == null) {
            throw ApiException.badRequest("criteria_required", "At least one matching criterion is required");
        }
        validateReferences(new WorkerData(null, null, null, null, null, null, null, orgUnitId, locationId, jobRoleId,
                null, null, null, null));
        BirthrightRule r = rules.save(new BirthrightRule(name, workerType, orgUnitId, includeSubUnits, jobRoleId,
                locationId, roleId));
        audit.record(AuditEntry.of("lifecycle.birthright_rule_created", "birthright_rule", r.getId())
                .detail("name", name).detail("roleId", roleId).build());
        return r;
    }

    public BirthrightRule setRuleActive(UUID id, boolean active) {
        BirthrightRule r = rules.findById(id).orElseThrow(() -> ApiException.notFound("Birthright rule", id));
        r.setActive(active);
        audit.record(AuditEntry.of(active ? "lifecycle.birthright_rule_enabled" : "lifecycle.birthright_rule_disabled",
                "birthright_rule", id).build());
        return r;
    }

    /** Re-applies all rules to all active engagements (after rule changes). */
    public int reapplyAllBirthright() {
        int n = 0;
        for (Employment e : employments.findByStatus(Employment.Status.ACTIVE, Pageable.unpaged())) {
            applyBirthright(e);
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- HR source ingestion

    public record HrIngestResult(int received, int joiners, int movers, int leavers, int unchanged,
                                 List<Map<String, Object>> errors) {
    }

    /** Idempotent HR feed processing; unchanged records (same hash) are skipped. */
    public Map<String, Object> ingestOne(WorkerData w, String source) {
        Optional<Employment> existing = employments.findByEmployeeNumber(w.employeeNumber());
        if (existing.isEmpty()) {
            Employment e = hire(w, source);
            if (w.endDate() != null && !w.endDate().isAfter(LocalDate.now())) {
                completeTermination(e, "HR record ended");
                return Map.of("result", "leaver");
            }
            return Map.of("result", "joiner");
        }
        Employment e = existing.get();
        if (hash(w).equals(e.getHrRecordHash())) {
            return Map.of("result", "unchanged");
        }
        if (e.getStatus() == Employment.Status.TERMINATED) {
            if (w.endDate() == null || w.endDate().isAfter(LocalDate.now())) {
                return Map.of("result", "rehire_required");
            }
            e.setHrRecordHash(hash(w));
            return Map.of("result", "unchanged");
        }
        update(e.getIdentityId(), w);
        if (w.endDate() != null && !w.endDate().isAfter(LocalDate.now())) {
            completeTermination(e, "HR record ended");
            return Map.of("result", "leaver");
        }
        return Map.of("result", "mover");
    }

    // ---------------------------------------------------------------- helpers

    private void validate(WorkerData w) {
        if (w.employeeNumber() == null || w.employeeNumber().isBlank() || w.workerType() == null
                || w.startDate() == null || w.username() == null) {
            throw ApiException.badRequest("invalid_worker", "employeeNumber, workerType, username and startDate are"
                    + " required");
        }
        if (w.endDate() != null && w.endDate().isBefore(w.startDate())) {
            throw ApiException.badRequest("invalid_end_date", "End date precedes start date");
        }
        requireSponsorAndEnd(w.workerType(), w.sponsorIdentityId(), w.endDate());
        validateReferences(w);
    }

    private static void requireSponsorAndEnd(Employment.WorkerType type, UUID sponsor, LocalDate end) {
        if (type == Employment.WorkerType.CONTRACTOR || type == Employment.WorkerType.VENDOR
                || type == Employment.WorkerType.GUEST) {
            if (sponsor == null) {
                throw ApiException.rule("sponsor_required", type + " engagements require a sponsor");
            }
            if (end == null) {
                throw ApiException.rule("end_date_required", type + " engagements require an end date");
            }
        }
    }

    private void validateReferences(WorkerData w) {
        if (w.orgUnitId() != null && !organization.unitExists(w.orgUnitId())) {
            throw ApiException.badRequest("unknown_org_unit", "Organisation unit not found");
        }
        if (w.locationId() != null && !organization.locationExists(w.locationId())) {
            throw ApiException.badRequest("unknown_location", "Location not found");
        }
        if (w.jobRoleId() != null && !organization.jobRoleExists(w.jobRoleId())) {
            throw ApiException.badRequest("unknown_job_role", "Job role not found");
        }
        for (UUID person : new UUID[]{w.managerIdentityId(), w.sponsorIdentityId()}) {
            if (person != null) {
                IdentitySummary s = identities.find(person).orElseThrow(() -> ApiException.badRequest(
                        "unknown_identity", "Manager/sponsor not found"));
                if (s.status() != LifecycleStatus.ACTIVE) {
                    throw ApiException.rule("inactive_manager", "Manager/sponsor must be active");
                }
            }
        }
    }

    private Employment load(UUID identityId) {
        return employments.findByIdentityId(identityId).orElseThrow(() -> ApiException.notFound("Employment",
                identityId));
    }

    private void logEvent(UUID identityId, String type, LocalDate effective, Map<String, Object> details) {
        jdbc.update("""
                INSERT INTO lifecycle.lifecycle_event (id, tenant_id, identity_id, event_type, effective_on, details,
                    created_at, created_by) VALUES (?,?,?,?,?,?::jsonb,?,?)""", Ids.newId(), TenantContext.require(),
                identityId, type, Date.valueOf(effective), Json.write(details), java.sql.Timestamp.from(Instant.now()),
                Actors.actorIdOrSystem());
    }

    static String hash(WorkerData w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("n", w.employeeNumber());
        m.put("t", w.workerType());
        m.put("g", w.givenName());
        m.put("f", w.familyName());
        m.put("e", w.email());
        m.put("o", w.orgUnitId());
        m.put("l", w.locationId());
        m.put("j", w.jobRoleId());
        m.put("m", w.managerIdentityId());
        m.put("s", w.sponsorIdentityId());
        m.put("sd", w.startDate());
        m.put("ed", w.endDate());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Json.write(m).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
