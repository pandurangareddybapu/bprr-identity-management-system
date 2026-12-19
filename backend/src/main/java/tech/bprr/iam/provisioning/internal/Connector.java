package tech.bprr.iam.provisioning.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Connector configuration for an application's target system. Credentials are stored encrypted (OpenBao). */
@Entity
@Table(schema = "provisioning", name = "connector")
public class Connector extends TenantScopedEntity {

    public enum Type { SCIM2, LDAP, MIDPOINT }
    public enum AuthType { BEARER, BASIC, LDAP_SIMPLE_BIND }
    public enum DeprovisionAction { DISABLE, DELETE }

    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(name = "connector_type", nullable = false)
    private Type type;
    @Column(name = "base_url", nullable = false)
    private String baseUrl;
    @Enumerated(EnumType.STRING)
    @Column(name = "auth_type", nullable = false)
    private AuthType authType;
    @Column(name = "encrypted_credentials")
    private String encryptedCredentials;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> settings = new HashMap<>();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attribute_mappings", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> attributeMappings = new HashMap<>();
    @Enumerated(EnumType.STRING)
    @Column(name = "deprovision_action", nullable = false)
    private DeprovisionAction deprovisionAction = DeprovisionAction.DISABLE;
    private boolean enabled;
    @Column(name = "last_reconciled_at")
    private Instant lastReconciledAt;

    protected Connector() {
    }

    Connector(UUID applicationId, String name, Type type, String baseUrl, AuthType authType,
              Map<String, Object> settings, Map<String, String> mappings, DeprovisionAction deprovisionAction) {
        this.applicationId = applicationId;
        this.name = name;
        this.type = type;
        this.baseUrl = baseUrl;
        this.authType = authType;
        this.settings = new HashMap<>(settings == null ? Map.of() : settings);
        this.attributeMappings = new HashMap<>(mappings == null ? Map.of() : mappings);
        this.deprovisionAction = deprovisionAction == null ? DeprovisionAction.DISABLE : deprovisionAction;
    }

    void update(String baseUrl, Map<String, Object> settings, Map<String, String> mappings,
                DeprovisionAction deprovisionAction) {
        if (baseUrl != null) {
            this.baseUrl = baseUrl;
        }
        if (settings != null) {
            this.settings = new HashMap<>(settings);
        }
        if (mappings != null) {
            this.attributeMappings = new HashMap<>(mappings);
        }
        if (deprovisionAction != null) {
            this.deprovisionAction = deprovisionAction;
        }
    }

    void setEncryptedCredentials(String v) { this.encryptedCredentials = v; }
    void setEnabled(boolean enabled) { this.enabled = enabled; }
    void reconciled() { this.lastReconciledAt = Instant.now(); }

    /** Context bound to ciphertext so credentials cannot be swapped between connectors. */
    String cipherContext() { return "provisioning-connector:" + getId(); }

    public UUID getApplicationId() { return applicationId; }
    public String getName() { return name; }
    public Type getType() { return type; }
    public String getBaseUrl() { return baseUrl; }
    public AuthType getAuthType() { return authType; }
    public String getEncryptedCredentials() { return encryptedCredentials; }
    public Map<String, Object> getSettings() { return settings; }
    public Map<String, String> getAttributeMappings() { return attributeMappings; }
    public DeprovisionAction getDeprovisionAction() { return deprovisionAction; }
    public boolean isEnabled() { return enabled; }
    public Instant getLastReconciledAt() { return lastReconciledAt; }
}
