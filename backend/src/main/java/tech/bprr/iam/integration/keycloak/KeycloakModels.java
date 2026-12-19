package tech.bprr.iam.integration.keycloak;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/** Subset of Keycloak Admin REST representations used by the platform. */
public final class KeycloakModels {

    private KeycloakModels() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserRepresentation(String id, String username, String email, String firstName, String lastName,
                                     Boolean enabled, Boolean emailVerified, Map<String, List<String>> attributes,
                                     List<String> requiredActions, Long createdTimestamp) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserSession(String id, String username, String userId, String ipAddress, Long start,
                              Long lastAccess, Boolean rememberMe, Map<String, String> clients) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Credential(String id, String type, String userLabel, Long createdDate) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Event(Long time, String type, String realmId, String clientId, String userId, String sessionId,
                        String ipAddress, String error, Map<String, String> details) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClientRepresentation(String id, String clientId, String name, String description, Boolean enabled,
                                       Boolean publicClient, Boolean bearerOnly, Boolean standardFlowEnabled,
                                       Boolean implicitFlowEnabled, Boolean directAccessGrantsEnabled,
                                       Boolean serviceAccountsEnabled, Boolean frontchannelLogout, String protocol,
                                       List<String> redirectUris, List<String> webOrigins, String rootUrl,
                                       String baseUrl, Map<String, String> attributes,
                                       List<String> defaultClientScopes, List<String> optionalClientScopes,
                                       List<ProtocolMapper> protocolMappers) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProtocolMapper(String id, String name, String protocol, String protocolMapper,
                                 Map<String, String> config) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClientScope(String id, String name, String description, String protocol,
                              Map<String, String> attributes, List<ProtocolMapper> protocolMappers) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClientSecret(String type, String value) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IdentityProvider(String alias, String displayName, String providerId, Boolean enabled,
                                   Boolean trustEmail, Boolean storeToken, String firstBrokerLoginFlowAlias,
                                   Map<String, String> config) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IdentityProviderMapper(String id, String name, String identityProviderAlias,
                                         String identityProviderMapper, Map<String, String> config) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Component(String id, String name, String providerId, String providerType, String parentId,
                            Map<String, List<String>> config) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SyncResult(Boolean ignored, Integer added, Integer updated, Integer removed, Integer failed,
                             String status) {
    }
}
