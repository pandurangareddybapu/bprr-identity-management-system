package tech.bprr.iam.application.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** BPRR record of a Keycloak client. Secrets are never stored; Keycloak holds them. */
@Entity
@Table(schema = "application", name = "application_client")
public class ApplicationClient extends TenantScopedEntity {

    public enum ClientType { PUBLIC, CONFIDENTIAL, MACHINE_TO_MACHINE }

    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "external_client_id", nullable = false)
    private String externalClientId;
    @Column(name = "keycloak_internal_id", nullable = false)
    private String keycloakInternalId;
    @Enumerated(EnumType.STRING)
    @Column(name = "client_type", nullable = false)
    private ClientType clientType;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "redirect_uris", nullable = false, columnDefinition = "jsonb")
    private List<String> redirectUris = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "web_origins", nullable = false, columnDefinition = "jsonb")
    private List<String> webOrigins = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "post_logout_uris", nullable = false, columnDefinition = "jsonb")
    private List<String> postLogoutUris = new ArrayList<>();
    @Column(name = "service_identity_id")
    private UUID serviceIdentityId;
    private boolean enabled = true;
    @Column(name = "secret_rotated_at")
    private Instant secretRotatedAt;

    protected ApplicationClient() {
    }

    ApplicationClient(UUID applicationId, String externalClientId, String keycloakInternalId, ClientType clientType,
                      List<String> redirectUris, List<String> webOrigins, List<String> postLogoutUris) {
        this.applicationId = applicationId;
        this.externalClientId = externalClientId;
        this.keycloakInternalId = keycloakInternalId;
        this.clientType = clientType;
        this.redirectUris = new ArrayList<>(redirectUris);
        this.webOrigins = new ArrayList<>(webOrigins);
        this.postLogoutUris = new ArrayList<>(postLogoutUris);
        if (clientType != ClientType.PUBLIC) {
            this.secretRotatedAt = Instant.now();
        }
    }

    void updateUris(List<String> redirectUris, List<String> webOrigins, List<String> postLogoutUris) {
        this.redirectUris = new ArrayList<>(redirectUris);
        this.webOrigins = new ArrayList<>(webOrigins);
        this.postLogoutUris = new ArrayList<>(postLogoutUris);
    }

    void secretRotated() { this.secretRotatedAt = Instant.now(); }
    void setEnabled(boolean enabled) { this.enabled = enabled; }
    void setServiceIdentityId(UUID id) { this.serviceIdentityId = id; }

    public UUID getApplicationId() { return applicationId; }
    public String getExternalClientId() { return externalClientId; }
    public String getKeycloakInternalId() { return keycloakInternalId; }
    public ClientType getClientType() { return clientType; }
    public List<String> getRedirectUris() { return redirectUris; }
    public List<String> getWebOrigins() { return webOrigins; }
    public List<String> getPostLogoutUris() { return postLogoutUris; }
    public UUID getServiceIdentityId() { return serviceIdentityId; }
    public boolean isEnabled() { return enabled; }
    public Instant getSecretRotatedAt() { return secretRotatedAt; }
}
