package tech.bprr.iam.authorization.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import tech.bprr.iam.authorization.internal.Permission;
import tech.bprr.iam.authorization.internal.Role;
import tech.bprr.iam.authorization.internal.RoleService;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1")
class RoleController {

    record RoleResponse(UUID id, String name, String description, String type, UUID applicationId,
                        UUID ownerIdentityId, boolean requestable, boolean privileged, Integer maxAssignmentDays,
                        String status, boolean system, Set<UUID> permissionIds, Set<UUID> entitlementIds,
                        Set<UUID> inheritsRoleIds, Instant createdAt) {
        static RoleResponse of(Role r) {
            return new RoleResponse(r.getId(), r.getName(), r.getDescription(), r.getType().name(),
                    r.getApplicationId(), r.getOwnerIdentityId(), r.isRequestable(), r.isPrivileged(),
                    r.getMaxAssignmentDays(), r.getStatus().name(), r.isSystem(), Set.copyOf(r.getPermissionIds()),
                    Set.copyOf(r.getEntitlementIds()), Set.copyOf(r.getInheritsRoleIds()), r.getCreatedAt());
        }
    }

    record CreateRoleRequest(@NotBlank @Size(max = 120) String name, @Size(max = 1000) String description,
                             @NotNull Role.Type type, UUID applicationId, UUID ownerIdentityId, boolean requestable,
                             boolean privileged, @Positive Integer maxAssignmentDays) {
    }

    record UpdateRoleRequest(@Size(max = 1000) String description, UUID ownerIdentityId, Boolean requestable,
                             Boolean privileged, Integer maxAssignmentDays) {
    }

    record PermissionKeys(@NotNull Set<String> permissions) {
    }

    record EntitlementIds(@NotNull Set<UUID> entitlementIds) {
    }

    record PermissionResponse(UUID id, String key, String resource, String action, String scopeType,
                              String description, boolean system, UUID applicationId) {
        static PermissionResponse of(Permission p) {
            return new PermissionResponse(p.getId(), p.getKey(), p.getResource(), p.getAction(), p.getScopeType(),
                    p.getDescription(), p.isSystem(), p.getApplicationId());
        }
    }

    record CreatePermissionRequest(@NotBlank String resource, @NotBlank String action, String scopeType,
                                   @Size(max = 500) String description, UUID applicationId) {
    }

    private final RoleService roles;

    RoleController(RoleService roles) {
        this.roles = roles;
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('role:read')")
    List<PermissionResponse> permissions() {
        return roles.listPermissions().stream().map(PermissionResponse::of).toList();
    }

    @PostMapping("/permissions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('role:manage')")
    PermissionResponse createPermission(@Valid @RequestBody CreatePermissionRequest r) {
        return PermissionResponse.of(roles.createPermission(r.resource(), r.action(),
                r.scopeType() == null ? "TENANT" : r.scopeType(), r.description(), r.applicationId()));
    }

    @DeleteMapping("/permissions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('role:manage')")
    void deletePermission(@PathVariable UUID id) {
        roles.deletePermission(id);
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('role:read')")
    PageResponse<RoleResponse> list(@RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(roles.search(q, Pagination.of(page, size, Sort.by("name"))), RoleResponse::of);
    }

    /** Catalog of roles any authenticated identity may request. */
    @GetMapping("/roles/requestable")
    List<RoleResponse> requestable() {
        return roles.requestableCatalog().stream().map(RoleResponse::of).toList();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse create(@Valid @RequestBody CreateRoleRequest r) {
        return RoleResponse.of(roles.create(r.name(), r.description(), r.type(), r.applicationId(),
                r.ownerIdentityId(), r.requestable(), r.privileged(), r.maxAssignmentDays()));
    }

    @GetMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('role:read')")
    RoleResponse get(@PathVariable UUID id) {
        return RoleResponse.of(roles.get(id));
    }

    @GetMapping("/roles/{id}/effective-permissions")
    @PreAuthorize("hasAuthority('role:read')")
    Set<String> effective(@PathVariable UUID id) {
        return roles.effectivePermissionKeys(id);
    }

    @PatchMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateRoleRequest r) {
        return RoleResponse.of(roles.update(id, r.description(), r.ownerIdentityId(), r.requestable(),
                r.privileged(), r.maxAssignmentDays()));
    }

    @PostMapping("/roles/{id}/retire")
    @PreAuthorize("hasAuthority('role:manage')")
    void retire(@PathVariable UUID id) {
        roles.retire(id);
    }

    @PutMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse setPermissions(@PathVariable UUID id, @Valid @RequestBody PermissionKeys r) {
        return RoleResponse.of(roles.setPermissions(id, r.permissions()));
    }

    @PutMapping("/roles/{id}/entitlements")
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse setEntitlements(@PathVariable UUID id, @Valid @RequestBody EntitlementIds r) {
        return RoleResponse.of(roles.setEntitlements(id, r.entitlementIds()));
    }

    @PutMapping("/roles/{id}/inherits/{parentId}")
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse inherit(@PathVariable UUID id, @PathVariable UUID parentId) {
        return RoleResponse.of(roles.addInheritance(id, parentId));
    }

    @DeleteMapping("/roles/{id}/inherits/{parentId}")
    @PreAuthorize("hasAuthority('role:manage')")
    RoleResponse uninherit(@PathVariable UUID id, @PathVariable UUID parentId) {
        return RoleResponse.of(roles.removeInheritance(id, parentId));
    }
}
