package tech.bprr.iam.application.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** OAuth scope of an API resource, realised as a Keycloak client scope carrying the API audience. */
@Entity
@Table(schema = "application", name = "api_scope")
public class ApiScope extends TenantScopedEntity {

    @Column(name = "api_resource_id", nullable = false)
    private UUID apiResourceId;
    @Column(nullable = false)
    private String name;
    private String description;
    @Column(name = "keycloak_scope_id", nullable = false)
    private String keycloakScopeId;

    protected ApiScope() {
    }

    ApiScope(UUID apiResourceId, String name, String description, String keycloakScopeId) {
        this.apiResourceId = apiResourceId;
        this.name = name;
        this.description = description;
        this.keycloakScopeId = keycloakScopeId;
    }

    public UUID getApiResourceId() { return apiResourceId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getKeycloakScopeId() { return keycloakScopeId; }
}
