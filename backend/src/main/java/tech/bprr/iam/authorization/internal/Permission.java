package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Permission {@code resource:action}; scope type says where it may be constrained (TENANT, ORG_UNIT, OWN). */
@Entity
@Table(schema = "authz", name = "permission")
public class Permission extends TenantScopedEntity {

    @Column(name = "perm_key", nullable = false, updatable = false)
    private String key;
    @Column(nullable = false, updatable = false)
    private String resource;
    @Column(nullable = false, updatable = false)
    private String action;
    @Column(name = "scope_type", nullable = false)
    private String scopeType;
    private String description;
    private boolean system;
    @Column(name = "application_id")
    private UUID applicationId;

    protected Permission() {
    }

    Permission(String resource, String action, String scopeType, String description, boolean system,
               UUID applicationId) {
        this.resource = resource;
        this.action = action;
        this.key = resource + ":" + action;
        this.scopeType = scopeType == null ? "TENANT" : scopeType;
        this.description = description;
        this.system = system;
        this.applicationId = applicationId;
    }

    void describe(String description) {
        this.description = description;
    }

    public String getKey() { return key; }
    public String getResource() { return resource; }
    public String getAction() { return action; }
    public String getScopeType() { return scopeType; }
    public String getDescription() { return description; }
    public boolean isSystem() { return system; }
    public UUID getApplicationId() { return applicationId; }
}
