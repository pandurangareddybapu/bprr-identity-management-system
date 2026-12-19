package tech.bprr.iam.authorization.internal;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleAssigned;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleDefinitionChanged;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleRevoked;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional
public class AssignmentService implements AuthorizationService {

    private final AssignmentRepository assignments;
    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final SodRuleRepository sodRules;
    private final SodExceptionRepository sodExceptions;
    private final RoleGraph graph;
    private final IdentityDirectory identities;
    private final ApplicationDirectory applications;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final Cache<String, EffectiveAccess> cache = Caffeine.newBuilder().maximumSize(50_000)
            .expireAfterWrite(Duration.ofSeconds(30)).build();

    AssignmentService(AssignmentRepository assignments, RoleRepository roles, PermissionRepository permissions,
                      SodRuleRepository sodRules, SodExceptionRepository sodExceptions, RoleGraph graph,
                      IdentityDirectory identities, ApplicationDirectory applications, AuditLog audit,
                      ApplicationEventPublisher events) {
        this.assignments = assignments;
        this.roles = roles;
        this.permissions = permissions;
        this.sodRules = sodRules;
        this.sodExceptions = sodExceptions;
        this.graph = graph;
        this.identities = identities;
        this.applications = applications;
        this.audit = audit;
        this.events = events;
    }

    // ----------------------------------------------------------------- effective access

    @Override
    @Transactional(readOnly = true)
    public EffectiveAccess effectiveAccess(UUID identityId) {
        String key = TenantContext.require() + ":" + identityId;
        return cache.get(key, k -> compute(identityId));
    }

    private EffectiveAccess compute(UUID identityId) {
        Instant now = Instant.now();
        List<RoleAssignment> active = assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE)
                .stream().filter(a -> a.effectiveAt(now)).toList();
        Set<String> unscoped = new HashSet<>();
        Map<String, Set<UUID>> scoped = new HashMap<>();
        Set<UUID> allRoles = new HashSet<>();
        boolean privileged = false;
        for (RoleAssignment a : active) {
            Map<UUID, Role> expanded = graph.expand(List.of(a.getRoleId()));
            allRoles.addAll(expanded.keySet());
            Set<UUID> permIds = expanded.values().stream().flatMap(r -> r.getPermissionIds().stream())
                    .collect(Collectors.toSet());
            privileged |= expanded.values().stream().anyMatch(Role::isPrivileged);
            Set<String> keys = permissions.findByIdIn(permIds).stream().map(Permission::getKey)
                    .collect(Collectors.toSet());
            if (a.getScopeOrgUnitId() == null) {
                unscoped.addAll(keys);
            } else {
                keys.forEach(k -> scoped.computeIfAbsent(k, x -> new HashSet<>()).add(a.getScopeOrgUnitId()));
            }
        }
        return new EffectiveAccess(identityId, Set.copyOf(unscoped), Map.copyOf(scoped), Set.copyOf(allRoles),
                privileged);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> effectiveEntitlements(UUID identityId) {
        Instant now = Instant.now();
        Set<UUID> roleIds = assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE).stream()
                .filter(a -> a.effectiveAt(now)).map(RoleAssignment::getRoleId).collect(Collectors.toSet());
        return graph.expand(roleIds).values().stream().flatMap(r -> r.getEntitlementIds().stream())
                .collect(Collectors.toSet());
    }

    @EventListener
    void evict(RoleAssigned e) {
        cache.invalidate(e.tenantId() + ":" + e.identityId());
    }

    @EventListener
    void evict(RoleRevoked e) {
        cache.invalidate(e.tenantId() + ":" + e.identityId());
    }

    @EventListener
    void evict(RoleDefinitionChanged e) {
        cache.invalidateAll();
    }

    // ----------------------------------------------------------------- role lookups

    @Override
    @Transactional(readOnly = true)
    public Optional<RoleSummary> findRole(UUID roleId) {
        return roles.findById(roleId).map(Role::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RoleSummary> findRoles(Collection<UUID> roleIds) {
        return roleIds.isEmpty() ? List.of() : roles.findByIdIn(roleIds).stream().map(Role::toSummary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RoleSummary> listActiveRoles() {
        return roles.findAll().stream().filter(r -> r.getStatus() == Role.Status.ACTIVE).map(Role::toSummary).toList();
    }

    // ----------------------------------------------------------------- assignment

    @Override
    public AssignmentSummary assign(AssignCommand c) {
        Role role = roles.findById(c.roleId()).orElseThrow(() -> ApiException.notFound("Role", c.roleId()));
        if (role.getStatus() != Role.Status.ACTIVE) {
            throw ApiException.rule("role_retired", "Role is retired");
        }
        IdentitySummary identity = identities.require(c.identityId());
        if (identity.status() == LifecycleStatus.TERMINATED || identity.status() == LifecycleStatus.MERGED) {
            throw ApiException.rule("identity_inactive", "Cannot assign roles to a " + identity.status()
                    + " identity");
        }
        if (role.getApplicationId() != null && !applications.require(role.getApplicationId()).active()) {
            throw ApiException.rule("application_inactive", "Role belongs to an application that is not active");
        }
        Instant from = c.validFrom() == null ? Instant.now() : c.validFrom();
        Instant until = c.validUntil();
        if (until != null && !until.isAfter(from)) {
            throw ApiException.badRequest("invalid_validity", "validUntil must be after validFrom");
        }
        if (role.getMaxAssignmentDays() != null && c.source() != AssignmentSource.BIRTHRIGHT) {
            Instant max = from.plus(role.getMaxAssignmentDays(), ChronoUnit.DAYS);
            if (until == null || until.isAfter(max)) {
                until = max;
            }
        }
        List<SodViolation> violations = checkSod(c.identityId(), List.of(c.roleId()));
        List<SodViolation> blocking = violations.stream().filter(v -> v.blocking()
                && !(c.allowMitigatedSod() && v.mitigationAllowed())).toList();
        if (!blocking.isEmpty()) {
            audit.recordIndependently(TenantContext.require(), AuditEntry.of("authz.assignment_blocked_sod",
                    "role_assignment", null).subject(c.identityId()).outcome(AuditEntry.Outcome.DENIED)
                    .detail("roleId", c.roleId()).detail("rules", blocking.stream().map(SodViolation::ruleName)
                            .toList()).build());
            throw ApiException.rule("sod_violation", "Assignment violates separation-of-duties rule(s): "
                    + blocking.stream().map(SodViolation::ruleName).collect(Collectors.joining(", ")));
        }
        // Idempotency: an equivalent active assignment is extended rather than duplicated.
        for (RoleAssignment existing : assignments.findByIdentityIdAndStatus(c.identityId(),
                RoleAssignment.Status.ACTIVE)) {
            if (existing.getRoleId().equals(c.roleId())
                    && java.util.Objects.equals(existing.getScopeOrgUnitId(), c.scopeOrgUnitId())) {
                Instant before = existing.getValidUntil();
                existing.extendTo(until);
                if (!java.util.Objects.equals(before, existing.getValidUntil())) {
                    audit.record(AuditEntry.of("authz.assignment_extended", "role_assignment", existing.getId())
                            .subject(c.identityId()).change("validUntil", before, existing.getValidUntil()).build());
                }
                return toSummary(existing, role);
            }
        }
        RoleAssignment a = assignments.save(new RoleAssignment(c.identityId(), c.roleId(), from, until, c.source(),
                c.sourceRef(), c.scopeOrgUnitId(), c.justification(), Actors.actorIdOrSystem()));
        Set<UUID> entitlements = graph.expand(List.of(role.getId())).values().stream()
                .flatMap(r -> r.getEntitlementIds().stream()).collect(Collectors.toSet());
        audit.record(AuditEntry.of("authz.role_assigned", "role_assignment", a.getId()).subject(c.identityId())
                .detail("roleId", role.getId()).detail("roleName", role.getName()).detail("source", c.source())
                .detail("sourceRef", c.sourceRef()).detail("validUntil", until)
                .detail("scopeOrgUnitId", c.scopeOrgUnitId()).detail("privileged", role.isPrivileged())
                .detail("sodWarnings", violations.stream().map(SodViolation::ruleName).toList()).build());
        events.publishEvent(new RoleAssigned(TenantContext.require(), a.getId(), c.identityId(), role.getId(),
                entitlements, until, c.source(), role.isPrivileged()));
        refreshPrivilegedFlag(c.identityId());
        return toSummary(a, role);
    }

    @Override
    public void revoke(UUID assignmentId, String reason, AssignmentSource source) {
        RoleAssignment a = assignments.findById(assignmentId)
                .orElseThrow(() -> ApiException.notFound("Assignment", assignmentId));
        if (a.getStatus() != RoleAssignment.Status.ACTIVE) {
            return;
        }
        a.revoke(Actors.actorIdOrSystem(), reason);
        afterRemoval(a, "authz.role_revoked", reason + (source == null ? "" : " (" + source + ")"));
    }

    @Override
    public void revokeAll(UUID identityId, String reason) {
        for (RoleAssignment a : assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE)) {
            a.revoke(Actors.actorIdOrSystem(), reason);
            afterRemoval(a, "authz.role_revoked", reason);
        }
    }

    @Override
    public void reconcile(UUID identityId, AssignmentSource source, Set<UUID> desired, String sourceRef) {
        List<RoleAssignment> current = assignments.findByIdentityIdAndSourceAndStatus(identityId, source,
                RoleAssignment.Status.ACTIVE);
        Set<UUID> held = current.stream().map(RoleAssignment::getRoleId).collect(Collectors.toSet());
        for (RoleAssignment a : current) {
            if (!desired.contains(a.getRoleId())) {
                a.revoke(Actors.actorIdOrSystem(), source + " rule no longer applies");
                afterRemoval(a, "authz.role_revoked", source + " reconciliation");
            }
        }
        for (UUID roleId : desired) {
            if (!held.contains(roleId)) {
                try {
                    assign(new AssignCommand(identityId, roleId, null, null, source, sourceRef, null,
                            source + " rule", false));
                } catch (ApiException e) {
                    audit.record(AuditEntry.of("authz.reconcile_skipped", "role", roleId).subject(identityId)
                            .outcome(AuditEntry.Outcome.FAILURE).reason(e.getMessage()).build());
                }
            }
        }
    }

    /** Expires time-bound assignments; called by the scheduler per tenant. */
    public int expireDue() {
        int n = 0;
        for (RoleAssignment a : assignments.findExpired(Instant.now())) {
            a.expire();
            afterRemoval(a, "authz.role_expired", "validity ended");
            n++;
        }
        return n;
    }

    public void moveAssignments(UUID fromIdentity, UUID toIdentity) {
        for (RoleAssignment a : assignments.findByIdentityIdAndStatus(fromIdentity, RoleAssignment.Status.ACTIVE)) {
            boolean duplicate = assignments.findByIdentityIdAndStatus(toIdentity, RoleAssignment.Status.ACTIVE)
                    .stream().anyMatch(b -> b.getRoleId().equals(a.getRoleId())
                            && java.util.Objects.equals(b.getScopeOrgUnitId(), a.getScopeOrgUnitId()));
            if (duplicate) {
                a.revoke(Actors.actorIdOrSystem(), "merged identity (duplicate assignment)");
                afterRemoval(a, "authz.role_revoked", "identity merged");
            } else {
                assign(new AssignCommand(toIdentity, a.getRoleId(), null, a.getValidUntil(), a.getSource(),
                        a.getSourceRef(), a.getScopeOrgUnitId(), "moved from merged identity " + fromIdentity, true));
                a.revoke(Actors.actorIdOrSystem(), "moved to " + toIdentity);
                afterRemoval(a, "authz.role_revoked", "identity merged");
            }
        }
    }

    private void afterRemoval(RoleAssignment a, String action, String reason) {
        Role role = roles.findById(a.getRoleId()).orElseThrow();
        Set<UUID> entitlements = graph.expand(List.of(role.getId())).values().stream()
                .flatMap(r -> r.getEntitlementIds().stream()).collect(Collectors.toSet());
        audit.record(AuditEntry.of(action, "role_assignment", a.getId()).subject(a.getIdentityId())
                .detail("roleId", role.getId()).detail("roleName", role.getName()).reason(reason).build());
        events.publishEvent(new RoleRevoked(TenantContext.require(), a.getId(), a.getIdentityId(), role.getId(),
                entitlements, reason));
        refreshPrivilegedFlag(a.getIdentityId());
    }

    private void refreshPrivilegedFlag(UUID identityId) {
        cache.invalidate(TenantContext.require() + ":" + identityId);
        Instant now = Instant.now();
        Set<UUID> roleIds = assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE).stream()
                .filter(x -> x.effectiveAt(now) || x.getValidFrom().isAfter(now)).map(RoleAssignment::getRoleId)
                .collect(Collectors.toSet());
        boolean privileged = graph.expand(roleIds).values().stream().anyMatch(Role::isPrivileged);
        identities.find(identityId).filter(i -> i.privileged() != privileged)
                .ifPresent(i -> identities.setPrivileged(identityId, privileged));
    }

    // ----------------------------------------------------------------- queries

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummary> activeAssignments(UUID identityId) {
        return summaries(assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE));
    }

    @Transactional(readOnly = true)
    public List<AssignmentSummary> history(UUID identityId) {
        return summaries(assignments.findByIdentityIdOrderByCreatedAtDesc(identityId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummary> activeAssignmentsForRoles(Collection<UUID> roleIds) {
        return roleIds.isEmpty() ? List.of() : summaries(assignments.findByRoleIdInAndStatus(roleIds,
                RoleAssignment.Status.ACTIVE));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummary> activeAssignmentsForApplication(UUID applicationId) {
        List<UUID> roleIds = roles.findByApplicationId(applicationId).stream().map(Role::getId).toList();
        return activeAssignmentsForRoles(roleIds);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummary> activeAssignmentsPrivileged() {
        return activeAssignmentsForRoles(roles.findByPrivilegedTrue().stream().map(Role::getId).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssignmentSummary> allActiveAssignments() {
        return summaries(assignments.findByStatus(RoleAssignment.Status.ACTIVE));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AssignmentSummary> findAssignment(UUID assignmentId) {
        return assignments.findById(assignmentId).map(a -> toSummary(a, roles.findById(a.getRoleId()).orElseThrow()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> identitiesWithPermission(String permission) {
        Optional<Permission> p = permissions.findByKey(permission);
        if (p.isEmpty()) {
            return List.of();
        }
        Set<UUID> direct = roles.findByAnyPermission(List.of(p.get().getId())).stream().map(Role::getId)
                .collect(Collectors.toSet());
        Set<UUID> all = new HashSet<>(direct);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (UUID id : List.copyOf(all)) {
                for (Role inheritor : roles.findInheritors(id)) {
                    grew |= all.add(inheritor.getId());
                }
            }
        }
        Instant now = Instant.now();
        return assignments.findByRoleIdInAndStatus(all, RoleAssignment.Status.ACTIVE).stream()
                .filter(a -> a.effectiveAt(now) && a.getScopeOrgUnitId() == null).map(RoleAssignment::getIdentityId)
                .distinct().toList();
    }

    // ----------------------------------------------------------------- SoD

    @Override
    @Transactional(readOnly = true)
    public List<SodViolation> checkSod(UUID identityId, Collection<UUID> candidateRoleIds) {
        List<SodRule> rules = sodRules.findByActiveTrue();
        if (rules.isEmpty()) {
            return List.of();
        }
        Instant now = Instant.now();
        Set<UUID> heldDirect = assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE).stream()
                .filter(a -> a.getValidUntil() == null || a.getValidUntil().isAfter(now))
                .map(RoleAssignment::getRoleId).collect(Collectors.toSet());
        Set<UUID> held = graph.expand(heldDirect).keySet();
        Set<UUID> exceptions = sodExceptions.findByIdentityIdAndExpiresAtAfter(identityId, now).stream()
                .map(SodException::getRuleId).collect(Collectors.toSet());
        List<SodViolation> out = new ArrayList<>();
        for (UUID candidate : candidateRoleIds) {
            Set<UUID> candidateExpanded = graph.expand(List.of(candidate)).keySet();
            Set<UUID> combined = new HashSet<>(held);
            // Other candidates in the same request also count.
            candidateRoleIds.stream().filter(x -> !x.equals(candidate))
                    .forEach(x -> combined.addAll(graph.expand(List.of(x)).keySet()));
            combined.addAll(candidateExpanded);
            for (SodRule rule : rules) {
                boolean touchesCandidate = candidateExpanded.contains(rule.getRoleAId())
                        || candidateExpanded.contains(rule.getRoleBId());
                if (touchesCandidate && combined.contains(rule.getRoleAId()) && combined.contains(rule.getRoleBId())) {
                    UUID conflicting = candidateExpanded.contains(rule.getRoleAId()) ? rule.getRoleBId()
                            : rule.getRoleAId();
                    out.add(new SodViolation(rule.getId(), rule.getName(), rule.getSeverity(), conflicting,
                            candidate, rule.isMitigationAllowed(), exceptions.contains(rule.getId())));
                }
            }
        }
        return out.stream().distinct().toList();
    }

    /** Scans all identities' current assignments for existing SoD conflicts (detective control). */
    @Transactional(readOnly = true)
    public Map<UUID, List<SodViolation>> scanAllSod() {
        Map<UUID, List<SodViolation>> result = new HashMap<>();
        List<SodRule> rules = sodRules.findByActiveTrue();
        if (rules.isEmpty()) {
            return result;
        }
        Set<UUID> ruleRoles = rules.stream().flatMap(r -> java.util.stream.Stream.of(r.getRoleAId(), r.getRoleBId()))
                .collect(Collectors.toSet());
        Set<UUID> candidates = new HashSet<>(ruleRoles);
        for (UUID id : List.copyOf(ruleRoles)) {
            roles.findInheritors(id).forEach(r -> candidates.add(r.getId()));
        }
        Set<UUID> identityIds = assignments.findByRoleIdInAndStatus(candidates, RoleAssignment.Status.ACTIVE).stream()
                .map(RoleAssignment::getIdentityId).collect(Collectors.toSet());
        for (UUID identityId : identityIds) {
            Set<UUID> heldDirect = assignments.findByIdentityIdAndStatus(identityId, RoleAssignment.Status.ACTIVE)
                    .stream().map(RoleAssignment::getRoleId).collect(Collectors.toSet());
            Set<UUID> held = graph.expand(heldDirect).keySet();
            Set<UUID> exceptions = sodExceptions.findByIdentityIdAndExpiresAtAfter(identityId, Instant.now()).stream()
                    .map(SodException::getRuleId).collect(Collectors.toSet());
            List<SodViolation> v = rules.stream().filter(r -> held.contains(r.getRoleAId())
                    && held.contains(r.getRoleBId())).map(r -> new SodViolation(r.getId(), r.getName(),
                    r.getSeverity(), r.getRoleBId(), r.getRoleAId(), r.isMitigationAllowed(),
                    exceptions.contains(r.getId()))).toList();
            if (!v.isEmpty()) {
                result.put(identityId, v);
            }
        }
        return result;
    }

    // ----------------------------------------------------------------- mapping

    private List<AssignmentSummary> summaries(List<RoleAssignment> list) {
        Map<UUID, Role> byId = roles.findByIdIn(list.stream().map(RoleAssignment::getRoleId).collect(
                Collectors.toSet())).stream().collect(Collectors.toMap(Role::getId, r -> r));
        return list.stream().map(a -> toSummary(a, byId.get(a.getRoleId()))).toList();
    }

    static AssignmentSummary toSummary(RoleAssignment a, Role role) {
        return new AssignmentSummary(a.getId(), a.getIdentityId(), a.getRoleId(), role == null ? null : role.getName(),
                a.getValidFrom(), a.getValidUntil(), a.getSource(), a.getSourceRef(), a.getScopeOrgUnitId(),
                a.getStatus().name(), role != null && role.isPrivileged(),
                role == null ? null : role.getApplicationId(), a.getCreatedAt(), a.getGrantedBy());
    }
}
