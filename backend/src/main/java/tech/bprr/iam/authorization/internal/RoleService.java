package tech.bprr.iam.authorization.internal;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationBootstrap;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleDefinitionChanged;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional
public class RoleService implements AuthorizationBootstrap {

    static final String TENANT_ADMIN_ROLE = "Tenant Administrator";
    private static final java.util.regex.Pattern SEGMENT = java.util.regex.Pattern.compile("^[a-z][a-z0-9-]{1,62}$");

    /** Built-in roles besides tenant administrator, each a least-privilege bundle. */
    static final Map<String, List<String>> BUILT_IN = Map.of(
            "Identity Administrator", List.of(Permissions.IDENTITY_READ, Permissions.IDENTITY_MANAGE,
                    Permissions.IDENTITY_LIFECYCLE, Permissions.IDENTITY_MERGE, Permissions.IDENTITY_BULK,
                    Permissions.ORG_READ, Permissions.WORKFORCE_MANAGE, Permissions.ROLE_READ),
            "Access Administrator", List.of(Permissions.ROLE_READ, Permissions.ROLE_MANAGE, Permissions.ROLE_ASSIGN,
                    Permissions.APP_READ, Permissions.IDENTITY_READ, Permissions.ACCESS_REQUEST_ADMIN,
                    Permissions.POLICY_MANAGE),
            "Auditor", List.of(Permissions.AUDIT_READ, Permissions.AUDIT_EXPORT, Permissions.REPORT_READ,
                    Permissions.GOVERNANCE_READ, Permissions.IDENTITY_READ, Permissions.ROLE_READ,
                    Permissions.APP_READ, Permissions.ORG_READ),
            "Security Operator", List.of(Permissions.RISK_MANAGE, Permissions.SESSION_MANAGE,
                    Permissions.AUDIT_READ, Permissions.IDENTITY_READ, Permissions.APPROVE_PRIVILEGED,
                    Permissions.PRIVILEGED_MANAGE),
            "Governance Officer", List.of(Permissions.REVIEW_MANAGE, Permissions.GOVERNANCE_READ,
                    Permissions.REPORT_READ, Permissions.IDENTITY_READ, Permissions.ROLE_READ,
                    Permissions.PRIVACY_MANAGE),
            "Application Administrator", List.of(Permissions.APP_READ, Permissions.APP_MANAGE,
                    Permissions.APP_CREDENTIALS, Permissions.PROVISIONING_MANAGE, Permissions.FEDERATION_MANAGE,
                    Permissions.IDENTITY_READ));

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final RoleGraph graph;
    private final AssignmentService assignments;
    private final IdentityDirectory identities;
    private final ApplicationDirectory applications;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    RoleService(RoleRepository roles, PermissionRepository permissions, RoleGraph graph,
                AssignmentService assignments, IdentityDirectory identities, ApplicationDirectory applications,
                AuditLog audit, ApplicationEventPublisher events) {
        this.roles = roles;
        this.permissions = permissions;
        this.graph = graph;
        this.assignments = assignments;
        this.identities = identities;
        this.applications = applications;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ bootstrap

    @Override
    public UUID seedTenant() {
        for (String key : Permissions.SYSTEM_CATALOG) {
            if (permissions.findByKey(key).isEmpty()) {
                String[] parts = key.split(":", 2);
                permissions.save(new Permission(parts[0], parts[1], "TENANT", "BPRR IAM system permission", true,
                        null));
            }
        }
        permissions.flush();
        Role admin = roles.findByName(TENANT_ADMIN_ROLE).orElseGet(() -> roles.save(new Role(TENANT_ADMIN_ROLE,
                "Full administration of this tenant", Role.Type.SYSTEM, null, null, false, true, null, true)));
        admin.getPermissionIds().addAll(permissions.findByKeyIn(Permissions.SYSTEM_CATALOG).stream()
                .map(Permission::getId).toList());
        BUILT_IN.forEach((name, perms) -> {
            Role r = roles.findByName(name).orElseGet(() -> roles.save(new Role(name, "Built-in role",
                    Role.Type.SYSTEM, null, null, true, perms.contains(Permissions.APPROVE_PRIVILEGED)
                    || perms.contains(Permissions.ROLE_ASSIGN) || perms.contains(Permissions.APP_CREDENTIALS),
                    365, true)));
            r.getPermissionIds().addAll(permissions.findByKeyIn(perms).stream().map(Permission::getId).toList());
        });
        return admin.getId();
    }

    @Override
    public void grantTenantAdministrator(UUID identityId) {
        Role admin = roles.findByName(TENANT_ADMIN_ROLE).orElseThrow(() -> new IllegalStateException(
                "Tenant not seeded"));
        assignments.assign(new AssignCommand(identityId, admin.getId(), null, null, AssignmentSource.SYSTEM,
                "tenant-onboarding", null, "Initial tenant administrator", false));
    }

    // ------------------------------------------------------------------ permissions

    @Transactional(readOnly = true)
    public List<Permission> listPermissions() {
        return permissions.findAllByOrderByKey();
    }

    public Permission createPermission(String resource, String action, String scopeType, String description,
                                       UUID applicationId) {
        if (!SEGMENT.matcher(resource).matches() || !SEGMENT.matcher(action).matches()) {
            throw ApiException.badRequest("invalid_permission", "resource and action must be lowercase kebab-case");
        }
        if (!Set.of("TENANT", "ORG_UNIT", "OWN").contains(scopeType)) {
            throw ApiException.badRequest("invalid_scope", "scopeType must be TENANT, ORG_UNIT or OWN");
        }
        if (Permissions.SYSTEM_CATALOG.stream().anyMatch(k -> k.startsWith(resource + ":"))) {
            throw ApiException.rule("reserved_resource", "Resource name is reserved for the platform");
        }
        if (applicationId != null) {
            applications.require(applicationId);
        }
        if (permissions.findByKey(resource + ":" + action).isPresent()) {
            throw ApiException.conflict("permission_exists", "Permission already exists");
        }
        Permission p = permissions.save(new Permission(resource, action, scopeType, description, false, applicationId));
        audit.record(AuditEntry.of("authz.permission_created", "permission", p.getId()).detail("key", p.getKey())
                .build());
        return p;
    }

    public void deletePermission(UUID id) {
        Permission p = permissions.findById(id).orElseThrow(() -> ApiException.notFound("Permission", id));
        if (p.isSystem()) {
            throw ApiException.rule("system_permission", "System permissions cannot be deleted");
        }
        if (!roles.findByAnyPermission(List.of(id)).isEmpty()) {
            throw ApiException.rule("permission_in_use", "Remove the permission from all roles first");
        }
        permissions.delete(p);
        audit.record(AuditEntry.of("authz.permission_deleted", "permission", id).detail("key", p.getKey()).build());
    }

    // ------------------------------------------------------------------ roles

    @Transactional(readOnly = true)
    public Page<Role> search(String q, Pageable pageable) {
        return roles.search(q == null || q.isBlank() ? null : q.trim(), pageable);
    }

    @Transactional(readOnly = true)
    public List<Role> requestableCatalog() {
        return roles.findByStatusAndRequestableTrueOrderByName(Role.Status.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Role get(UUID id) {
        return roles.findById(id).orElseThrow(() -> ApiException.notFound("Role", id));
    }

    @Transactional(readOnly = true)
    public Set<String> effectivePermissionKeys(UUID roleId) {
        Set<UUID> ids = new HashSet<>();
        graph.expand(List.of(roleId)).values().forEach(r -> ids.addAll(r.getPermissionIds()));
        Set<String> keys = new java.util.TreeSet<>();
        permissions.findByIdIn(ids).forEach(p -> keys.add(p.getKey()));
        return keys;
    }

    public Role create(String name, String description, Role.Type type, UUID applicationId, UUID ownerId,
                       boolean requestable, boolean privileged, Integer maxDays) {
        if (type == Role.Type.SYSTEM) {
            throw ApiException.badRequest("invalid_role_type", "SYSTEM roles are created by the platform");
        }
        if (roles.existsByName(name)) {
            throw ApiException.conflict("role_exists", "Role name already in use");
        }
        if (type == Role.Type.APPLICATION && applicationId == null) {
            throw ApiException.badRequest("application_required", "Application roles need an applicationId");
        }
        if (applicationId != null) {
            applications.require(applicationId);
        }
        if (ownerId != null) {
            identities.require(ownerId);
        }
        if (requestable && ownerId == null && applicationId == null) {
            throw ApiException.rule("owner_required", "Requestable roles need an owner (approver) or application");
        }
        Role role = roles.save(new Role(name, description, type, applicationId, ownerId, requestable, privileged,
                maxDays, false));
        audit.record(AuditEntry.of("authz.role_created", "role", role.getId()).detail("name", name)
                .detail("type", type).detail("privileged", role.isPrivileged()).build());
        return role;
    }

    public Role update(UUID id, String description, UUID ownerId, Boolean requestable, Boolean privileged,
                       Integer maxDays) {
        Role role = get(id);
        if (ownerId != null) {
            identities.require(ownerId);
        }
        boolean wasPrivileged = role.isPrivileged();
        role.update(description, ownerId, requestable, privileged, maxDays);
        audit.record(AuditEntry.of("authz.role_updated", "role", id).change("privileged", wasPrivileged,
                role.isPrivileged()).detail("requestable", role.isRequestable()).build());
        changed(role, Set.of(), Set.of());
        return role;
    }

    public void retire(UUID id) {
        Role role = get(id);
        if (assignments.activeAssignmentsForRoles(List.of(id)).size() > 0) {
            throw ApiException.rule("role_in_use", "Revoke active assignments before retiring the role");
        }
        role.retire();
        audit.record(AuditEntry.of("authz.role_retired", "role", id).build());
        changed(role, Set.of(), Set.of());
    }

    public Role setPermissions(UUID id, Set<String> keys) {
        Role role = get(id);
        role.requireMutable();
        List<Permission> found = permissions.findByKeyIn(keys);
        if (found.size() != keys.size()) {
            throw ApiException.badRequest("unknown_permission", "One or more permissions do not exist");
        }
        Set<String> before = effectiveDirectKeys(role);
        role.getPermissionIds().clear();
        role.getPermissionIds().addAll(found.stream().map(Permission::getId).toList());
        audit.record(AuditEntry.of("authz.role_permissions_changed", "role", id).change("permissions", before,
                new java.util.TreeSet<>(keys)).build());
        changed(role, Set.of(), Set.of());
        return role;
    }

    public Role setEntitlements(UUID id, Set<UUID> entitlementIds) {
        Role role = get(id);
        role.requireMutable();
        var found = applications.entitlements(entitlementIds);
        if (found.size() != entitlementIds.size() || found.stream().anyMatch(e -> !e.active())) {
            throw ApiException.badRequest("unknown_entitlement", "One or more entitlements do not exist or are inactive");
        }
        if (role.getApplicationId() != null && found.stream().anyMatch(e ->
                !e.applicationId().equals(role.getApplicationId()))) {
            throw ApiException.rule("entitlement_application", "Application roles may only map that application's"
                    + " entitlements");
        }
        Set<UUID> before = Set.copyOf(role.getEntitlementIds());
        role.getEntitlementIds().clear();
        role.getEntitlementIds().addAll(entitlementIds);
        Set<UUID> added = new HashSet<>(entitlementIds);
        added.removeAll(before);
        Set<UUID> removed = new HashSet<>(before);
        removed.removeAll(entitlementIds);
        audit.record(AuditEntry.of("authz.role_entitlements_changed", "role", id).detail("added", added)
                .detail("removed", removed).build());
        changed(role, added, removed);
        return role;
    }

    public Role addInheritance(UUID id, UUID inheritsId) {
        Role role = get(id);
        role.requireMutable();
        get(inheritsId);
        if (id.equals(inheritsId) || graph.wouldCycle(id, inheritsId)) {
            throw ApiException.rule("role_cycle", "Inheritance would create a cycle");
        }
        role.getInheritsRoleIds().add(inheritsId);
        audit.record(AuditEntry.of("authz.role_inheritance_added", "role", id).detail("inherits", inheritsId).build());
        changed(role, Set.of(), Set.of());
        return role;
    }

    public Role removeInheritance(UUID id, UUID inheritsId) {
        Role role = get(id);
        role.requireMutable();
        role.getInheritsRoleIds().remove(inheritsId);
        audit.record(AuditEntry.of("authz.role_inheritance_removed", "role", id).detail("inherits", inheritsId)
                .build());
        changed(role, Set.of(), Set.of());
        return role;
    }

    private Set<String> effectiveDirectKeys(Role role) {
        Set<String> keys = new java.util.TreeSet<>();
        permissions.findByIdIn(role.getPermissionIds()).forEach(p -> keys.add(p.getKey()));
        return keys;
    }

    private void changed(Role role, Set<UUID> added, Set<UUID> removed) {
        events.publishEvent(new RoleDefinitionChanged(TenantContext.require(), role.getId(), added, removed));
    }
}
