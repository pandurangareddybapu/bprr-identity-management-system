package tech.bprr.iam.federation.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Metadata of an external IdP brokered by the tenant realm (no secrets are stored here). */
@Entity
@Table(schema = "federation", name = "identity_provider")
public class IdentityProviderConfig extends TenantScopedEntity {

    public enum Protocol { OIDC, SAML }

    @Column(nullable = false, updatable = false)
    private String alias;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Protocol protocol;
    @Column(name = "display_name", nullable = false)
    private String displayName;
    private boolean enabled = true;
    @Column(name = "discovery_url", nullable = false)
    private String discoveryUrl;
    private String issuer;
    @Column(name = "client_id")
    private String clientId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "home_domains", nullable = false, columnDefinition = "jsonb")
    private List<String> homeDomains = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "claim_mappings", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> claimMappings = new HashMap<>();
    @Column(name = "sync_mode", nullable = false)
    private String syncMode = "FORCE";
    @Column(name = "trust_email")
    private boolean trustEmail;

    protected IdentityProviderConfig() {
    }

    IdentityProviderConfig(String alias, Protocol protocol, String displayName, String discoveryUrl, String issuer,
                           String clientId, List<String> homeDomains, Map<String, String> claimMappings,
                           String syncMode, boolean trustEmail) {
        this.alias = alias;
        this.protocol = protocol;
        this.displayName = displayName;
        this.discoveryUrl = discoveryUrl;
        this.issuer = issuer;
        this.clientId = clientId;
        this.homeDomains = new ArrayList<>(homeDomains == null ? List.of() : homeDomains);
        this.claimMappings = new HashMap<>(claimMappings == null ? Map.of() : claimMappings);
        this.syncMode = syncMode == null ? "FORCE" : syncMode;
        this.trustEmail = trustEmail;
    }

    void update(String displayName, Boolean enabled, List<String> homeDomains, Map<String, String> mappings) {
        if (displayName != null) {
            this.displayName = displayName;
        }
        if (enabled != null) {
            this.enabled = enabled;
        }
        if (homeDomains != null) {
            this.homeDomains = new ArrayList<>(homeDomains);
        }
        if (mappings != null) {
            this.claimMappings = new HashMap<>(mappings);
        }
    }

    public String getAlias() { return alias; }
    public Protocol getProtocol() { return protocol; }
    public String getDisplayName() { return displayName; }
    public boolean isEnabled() { return enabled; }
    public String getDiscoveryUrl() { return discoveryUrl; }
    public String getIssuer() { return issuer; }
    public String getClientId() { return clientId; }
    public List<String> getHomeDomains() { return homeDomains; }
    public Map<String, String> getClaimMappings() { return claimMappings; }
    public String getSyncMode() { return syncMode; }
    public boolean isTrustEmail() { return trustEmail; }
}
