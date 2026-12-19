package tech.bprr.iam.authorization.internal;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import tech.bprr.iam.authorization.AuthorizationService.RoleSummary;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "authz", name = "role")
public class Role extends TenantScopedEntity {

    public enum Type { BUSINESS, APPLICATION, PRIVILEGED, SYSTEM }
    public enum Status { ACTIVE, RETIRED }

    @Column(nullable = false)
    private String name;
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(name = "role_type", nullable = false)
    private Type type;
    @Column(name = "application_id")
    private UUID applicationId;
    @Column(name = "owner_identity_id")
    private UUID ownerIdentityId;
    private boolean requestable;
    private boolean privileged;
    @Column(name = "max_assignment_days")
    private Integer maxAssignmentDays;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;
    private boolean system;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "authz", name = "role_permission", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_id")
    private Set<UUID> permissionIds = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "authz", name = "role_entitlement", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "entitlement_id")
    private Set<UUID> entitlementIds = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "authz", name = "role_inheritance", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "inherits_role_id")
    private Set<UUID> inheritsRoleIds = new HashSet<>();

    protected Role() {
    }

    Role(String name, String description, Type type, UUID applicationId, UUID ownerIdentityId, boolean requestable,
         boolean privileged, Integer maxAssignmentDays, boolean system) {
        this.name = name;
        this.description = description;
        this.type = type;
        this.applicationId = applicationId;
        this.ownerIdentityId = ownerIdentityId;
        this.requestable = requestable;
        this.privileged = privileged || type == Type.PRIVILEGED;
        this.maxAssignmentDays = maxAssignmentDays;
        this.system = system;
    }

    void update(String description, UUID ownerIdentityId, Boolean requestable, Boolean privileged,
                Integer maxAssignmentDays) {
        requireMutable();
        if (description != null) {
            this.description = description;
        }
        if (ownerIdentityId != null) {
            this.ownerIdentityId = ownerIdentityId;
        }
        if (requestable != null) {
            this.requestable = requestable;
        }
        if (privileged != null) {
            this.privileged = privileged || type == Type.PRIVILEGED;
        }
        if (maxAssignmentDays != null) {
            this.maxAssignmentDays = maxAssignmentDays <= 0 ? null : maxAssignmentDays;
        }
    }

    void retire() {
        requireMutable();
        this.status = Status.RETIRED;
        this.requestable = false;
    }

    void requireMutable() {
        if (system) {
            throw ApiException.rule("system_role", "System roles are managed by the platform");
        }
        if (status == Status.RETIRED) {
            throw ApiException.rule("role_retired", "Role is retired");
        }
    }

    RoleSummary toSummary() {
        return new RoleSummary(getId(), name, type.name(), applicationId, ownerIdentityId, requestable, privileged,
                maxAssignmentDays, status.name(), Set.copyOf(entitlementIds));
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public Type getType() { return type; }
    public UUID getApplicationId() { return applicationId; }
    public UUID getOwnerIdentityId() { return ownerIdentityId; }
    public boolean isRequestable() { return requestable; }
    public boolean isPrivileged() { return privileged; }
    public Integer getMaxAssignmentDays() { return maxAssignmentDays; }
    public Status getStatus() { return status; }
    public boolean isSystem() { return system; }
    public Set<UUID> getPermissionIds() { return permissionIds; }
    public Set<UUID> getEntitlementIds() { return entitlementIds; }
    public Set<UUID> getInheritsRoleIds() { return inheritsRoleIds; }
}
