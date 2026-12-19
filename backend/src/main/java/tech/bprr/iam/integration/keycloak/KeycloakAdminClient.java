package tech.bprr.iam.integration.keycloak;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ClientRepresentation;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ClientScope;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ClientSecret;
import tech.bprr.iam.integration.keycloak.KeycloakModels.Credential;
import tech.bprr.iam.integration.keycloak.KeycloakModels.Event;
import tech.bprr.iam.integration.keycloak.KeycloakModels.IdentityProvider;
import tech.bprr.iam.integration.keycloak.KeycloakModels.IdentityProviderMapper;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ProtocolMapper;
import tech.bprr.iam.integration.keycloak.KeycloakModels.SyncResult;
import tech.bprr.iam.integration.keycloak.KeycloakModels.UserRepresentation;
import tech.bprr.iam.integration.keycloak.KeycloakModels.UserSession;
import tech.bprr.iam.shared.error.ApiException;

/**
 * Keycloak Admin REST API adapter. Keycloak remains authoritative for credentials, sessions, authentication
 * flows and protocol configuration; BPRR only orchestrates through this documented API.
 */
@Component
@CircuitBreaker(name = "keycloak")
public class KeycloakAdminClient {

    private static final Logger log = LoggerFactory.getLogger(KeycloakAdminClient.class);

    private final KeycloakProperties props;
    private final RestClient http;
    private final ReentrantLock tokenLock = new ReentrantLock();
    private volatile String accessToken;
    private volatile Instant accessTokenExpiry = Instant.EPOCH;

    public KeycloakAdminClient(KeycloakProperties props, RestClient.Builder builder) {
        this.props = props;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(props.connectTimeout() == null ? Duration.ofSeconds(5) : props.connectTimeout());
        rf.setReadTimeout(props.readTimeout() == null ? Duration.ofSeconds(20) : props.readTimeout());
        this.http = builder.clone().baseUrl(KeycloakProperties.stripSlash(props.serverUrl())).requestFactory(rf)
                .build();
    }

    // ---------------------------------------------------------------- realms

    public boolean realmExists(String realm) {
        try {
            get("/admin/realms/{realm}", Map.class, realm);
            return true;
        } catch (ApiException e) {
            if (e.status() == HttpStatus.NOT_FOUND) {
                return false;
            }
            throw e;
        }
    }

    public void createRealm(Map<String, Object> realmRepresentation) {
        exchange(() -> authed(http.post().uri("/admin/realms")).contentType(MediaType.APPLICATION_JSON)
                .body(realmRepresentation).retrieve().toBodilessEntity());
    }

    public void updateRealm(String realm, Map<String, Object> partial) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}", realm)).contentType(MediaType.APPLICATION_JSON)
                .body(partial).retrieve().toBodilessEntity());
    }

    // ---------------------------------------------------------------- users

    public String createUser(String realm, UserRepresentation user) {
        ResponseEntity<Void> response = exchange(() -> authed(http.post().uri("/admin/realms/{realm}/users", realm))
                .contentType(MediaType.APPLICATION_JSON).body(user).retrieve().toBodilessEntity());
        return idFromLocation(response);
    }

    public Optional<UserRepresentation> findUserByUsername(String realm, String username) {
        List<UserRepresentation> users = exchange(() -> authed(http.get().uri(u -> u
                .path("/admin/realms/{realm}/users").queryParam("username", username).queryParam("exact", true)
                .build(realm))).retrieve().body(new ParameterizedTypeReference<List<UserRepresentation>>() {
        }));
        return users == null ? Optional.empty() : users.stream().findFirst();
    }

    public UserRepresentation getUser(String realm, String userId) {
        return get("/admin/realms/{realm}/users/{id}", UserRepresentation.class, realm, userId);
    }

    public void updateUser(String realm, String userId, UserRepresentation user) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}/users/{id}", realm, userId))
                .contentType(MediaType.APPLICATION_JSON).body(user).retrieve().toBodilessEntity());
    }

    public void deleteUser(String realm, String userId) {
        delete("/admin/realms/{realm}/users/{id}", realm, userId);
    }

    /** Sends Keycloak's own action email (verify email, set password, configure OTP...). */
    public void executeActionsEmail(String realm, String userId, List<String> actions, String clientId,
                                    String redirectUri, int lifespanSeconds) {
        exchange(() -> authed(http.put().uri(u -> {
            UriBuilder b = u.path("/admin/realms/{realm}/users/{id}/execute-actions-email")
                    .queryParam("lifespan", lifespanSeconds);
            if (clientId != null && redirectUri != null) {
                b.queryParam("client_id", clientId).queryParam("redirect_uri", redirectUri);
            }
            return b.build(realm, userId);
        })).contentType(MediaType.APPLICATION_JSON).body(actions).retrieve().toBodilessEntity());
    }

    public void logoutUser(String realm, String userId) {
        exchange(() -> authed(http.post().uri("/admin/realms/{realm}/users/{id}/logout", realm, userId)).retrieve()
                .toBodilessEntity());
    }

    public List<UserSession> userSessions(String realm, String userId) {
        return list("/admin/realms/{realm}/users/{id}/sessions", new ParameterizedTypeReference<>() {
        }, realm, userId);
    }

    public void deleteSession(String realm, String sessionId) {
        delete("/admin/realms/{realm}/sessions/{session}", realm, sessionId);
    }

    public List<Credential> credentials(String realm, String userId) {
        return list("/admin/realms/{realm}/users/{id}/credentials", new ParameterizedTypeReference<>() {
        }, realm, userId);
    }

    public void deleteCredential(String realm, String userId, String credentialId) {
        delete("/admin/realms/{realm}/users/{id}/credentials/{cred}", realm, userId, credentialId);
    }

    public List<Event> events(String realm, long fromEpochMillis, int first, int max, List<String> types) {
        // Keycloak's dateFrom filter is day-granular; callers filter precisely on event.time.
        String day = java.time.LocalDate.ofInstant(Instant.ofEpochMilli(fromEpochMillis), java.time.ZoneOffset.UTC)
                .toString();
        List<Event> events = exchange(() -> authed(http.get().uri(u -> {
            UriBuilder b = u.path("/admin/realms/{realm}/events").queryParam("dateFrom", day)
                    .queryParam("first", first).queryParam("max", max).queryParam("direction", "asc");
            types.forEach(t -> b.queryParam("type", t));
            return b.build(realm);
        })).retrieve().body(new ParameterizedTypeReference<List<Event>>() {
        }));
        return events == null ? List.of() : events;
    }

    // ---------------------------------------------------------------- clients

    public String createClient(String realm, ClientRepresentation client) {
        return idFromLocation(exchange(() -> authed(http.post().uri("/admin/realms/{realm}/clients", realm))
                .contentType(MediaType.APPLICATION_JSON).body(client).retrieve().toBodilessEntity()));
    }

    public ClientRepresentation getClient(String realm, String internalId) {
        return get("/admin/realms/{realm}/clients/{id}", ClientRepresentation.class, realm, internalId);
    }

    public void updateClient(String realm, String internalId, ClientRepresentation client) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}/clients/{id}", realm, internalId))
                .contentType(MediaType.APPLICATION_JSON).body(client).retrieve().toBodilessEntity());
    }

    public void deleteClient(String realm, String internalId) {
        delete("/admin/realms/{realm}/clients/{id}", realm, internalId);
    }

    /** Generates a new client secret. The value is returned to the caller once and never persisted by BPRR. */
    public String regenerateClientSecret(String realm, String internalId) {
        ClientSecret secret = exchange(() -> authed(http.post()
                .uri("/admin/realms/{realm}/clients/{id}/client-secret", realm, internalId)).retrieve()
                .body(ClientSecret.class));
        return secret == null ? null : secret.value();
    }

    public UserRepresentation serviceAccountUser(String realm, String internalId) {
        return get("/admin/realms/{realm}/clients/{id}/service-account-user", UserRepresentation.class, realm,
                internalId);
    }

    public String createClientScope(String realm, ClientScope scope) {
        return idFromLocation(exchange(() -> authed(http.post().uri("/admin/realms/{realm}/client-scopes", realm))
                .contentType(MediaType.APPLICATION_JSON).body(scope).retrieve().toBodilessEntity()));
    }

    public void deleteClientScope(String realm, String scopeId) {
        delete("/admin/realms/{realm}/client-scopes/{id}", realm, scopeId);
    }

    public void addOptionalClientScope(String realm, String clientInternalId, String scopeId) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}/clients/{id}/optional-client-scopes/{scope}",
                realm, clientInternalId, scopeId)).retrieve().toBodilessEntity());
    }

    public void removeOptionalClientScope(String realm, String clientInternalId, String scopeId) {
        delete("/admin/realms/{realm}/clients/{id}/optional-client-scopes/{scope}", realm, clientInternalId, scopeId);
    }

    public void addClientProtocolMapper(String realm, String clientInternalId, ProtocolMapper mapper) {
        exchange(() -> authed(http.post().uri("/admin/realms/{realm}/clients/{id}/protocol-mappers/models", realm,
                clientInternalId)).contentType(MediaType.APPLICATION_JSON).body(mapper).retrieve()
                .toBodilessEntity());
    }

    // ---------------------------------------------------------------- federation

    public void createIdentityProvider(String realm, IdentityProvider idp) {
        exchange(() -> authed(http.post().uri("/admin/realms/{realm}/identity-provider/instances", realm))
                .contentType(MediaType.APPLICATION_JSON).body(idp).retrieve().toBodilessEntity());
    }

    public void updateIdentityProvider(String realm, String alias, IdentityProvider idp) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}/identity-provider/instances/{alias}", realm,
                alias)).contentType(MediaType.APPLICATION_JSON).body(idp).retrieve().toBodilessEntity());
    }

    public void deleteIdentityProvider(String realm, String alias) {
        delete("/admin/realms/{realm}/identity-provider/instances/{alias}", realm, alias);
    }

    public List<IdentityProviderMapper> identityProviderMappers(String realm, String alias) {
        return list("/admin/realms/{realm}/identity-provider/instances/{alias}/mappers",
                new ParameterizedTypeReference<>() {
                }, realm, alias);
    }

    public void createIdentityProviderMapper(String realm, String alias, IdentityProviderMapper mapper) {
        exchange(() -> authed(http.post().uri("/admin/realms/{realm}/identity-provider/instances/{alias}/mappers",
                realm, alias)).contentType(MediaType.APPLICATION_JSON).body(mapper).retrieve().toBodilessEntity());
    }

    public void deleteIdentityProviderMapper(String realm, String alias, String mapperId) {
        delete("/admin/realms/{realm}/identity-provider/instances/{alias}/mappers/{id}", realm, alias, mapperId);
    }

    /** Imports SAML IdP metadata through Keycloak's own parser. */
    @SuppressWarnings("unchecked")
    public Map<String, String> importIdentityProviderConfig(String realm, String providerId, String fromUrl) {
        return exchange(() -> authed(http.post().uri("/admin/realms/{realm}/identity-provider/import-config", realm))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("providerId", providerId, "fromUrl", fromUrl))
                .retrieve().body(Map.class));
    }

    public String createComponent(String realm, KeycloakModels.Component component) {
        return idFromLocation(exchange(() -> authed(http.post().uri("/admin/realms/{realm}/components", realm))
                .contentType(MediaType.APPLICATION_JSON).body(component).retrieve().toBodilessEntity()));
    }

    public void updateComponent(String realm, String id, KeycloakModels.Component component) {
        exchange(() -> authed(http.put().uri("/admin/realms/{realm}/components/{id}", realm, id))
                .contentType(MediaType.APPLICATION_JSON).body(component).retrieve().toBodilessEntity());
    }

    public void deleteComponent(String realm, String id) {
        delete("/admin/realms/{realm}/components/{id}", realm, id);
    }

    public SyncResult syncUserStorage(String realm, String componentId, boolean full) {
        return exchange(() -> authed(http.post().uri(u -> u.path("/admin/realms/{realm}/user-storage/{id}/sync")
                .queryParam("action", full ? "triggerFullSync" : "triggerChangedUsersSync").build(realm,
                        componentId))).retrieve().body(SyncResult.class));
    }

    public void testLdapConnection(String realm, Map<String, String> settings) {
        exchange(() -> authed(http.post().uri("/admin/realms/{realm}/testLDAPConnection", realm))
                .contentType(MediaType.APPLICATION_JSON).body(settings).retrieve().toBodilessEntity());
    }

    public String realmId(String realm) {
        Map<?, ?> rep = get("/admin/realms/{realm}", Map.class, realm);
        return rep == null ? null : (String) rep.get("id");
    }

    // ---------------------------------------------------------------- plumbing

    public boolean ping() {
        try {
            token();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private <T> T get(String path, Class<T> type, Object... vars) {
        return exchange(() -> authed(http.get().uri(path, vars)).retrieve().body(type));
    }

    private <T> List<T> list(String path, ParameterizedTypeReference<List<T>> type, Object... vars) {
        List<T> result = exchange(() -> authed(http.get().uri(path, vars)).retrieve().body(type));
        return result == null ? List.of() : result;
    }

    private void delete(String path, Object... vars) {
        exchange(() -> authed(http.delete().uri(path, vars)).retrieve().toBodilessEntity());
    }

    private <S extends RestClient.RequestHeadersSpec<?>> S authed(S spec) {
        spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token());
        return spec;
    }

    private <T> T exchange(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 401) {
                accessTokenExpiry = Instant.EPOCH; // force refresh on next call
            }
            HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
            String message = safeMessage(e.getResponseBodyAsString());
            log.warn("Keycloak admin API returned {}: {}", status.value(), message);
            throw switch (status) {
                case NOT_FOUND -> new ApiException(HttpStatus.NOT_FOUND, "keycloak_not_found",
                        "Resource not found in identity provider");
                case CONFLICT -> ApiException.conflict("keycloak_conflict", message);
                case BAD_REQUEST -> ApiException.badRequest("keycloak_rejected", message);
                default -> ApiException.upstream("keycloak", "Identity provider request failed");
            };
        } catch (RestClientException e) {
            log.warn("Keycloak admin API unavailable: {}", e.getMessage());
            throw ApiException.upstream("keycloak", "Identity provider is unavailable");
        }
    }

    @SuppressWarnings("unchecked")
    private static String safeMessage(String body) {
        if (body == null || body.isBlank()) {
            return "Request rejected by identity provider";
        }
        try {
            Map<String, Object> m = tech.bprr.iam.shared.json.Json.read(body, Map.class);
            Object msg = m.getOrDefault("errorMessage", m.getOrDefault("error_description", m.get("error")));
            return msg == null ? "Request rejected by identity provider" : msg.toString();
        } catch (RuntimeException e) {
            return "Request rejected by identity provider";
        }
    }

    private static String idFromLocation(ResponseEntity<?> response) {
        URI location = response.getHeaders().getLocation();
        if (location == null) {
            throw ApiException.upstream("keycloak", "Identity provider did not return a resource location");
        }
        String path = location.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    @SuppressWarnings("unchecked")
    private String token() {
        if (accessToken != null && Instant.now().isBefore(accessTokenExpiry)) {
            return accessToken;
        }
        tokenLock.lock();
        try {
            if (accessToken != null && Instant.now().isBefore(accessTokenExpiry)) {
                return accessToken;
            }
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", props.adminClientId());
            form.add("client_secret", props.adminClientSecret());
            Map<String, Object> body;
            try {
                body = http.post().uri("/realms/{realm}/protocol/openid-connect/token", props.adminRealm())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
            } catch (RestClientException e) {
                log.warn("Cannot obtain Keycloak admin token: {}", e.getMessage());
                throw ApiException.upstream("keycloak", "Identity provider is unavailable");
            }
            if (body == null || body.get("access_token") == null) {
                throw ApiException.upstream("keycloak", "Identity provider returned no token");
            }
            accessToken = (String) body.get("access_token");
            long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 60;
            accessTokenExpiry = Instant.now().plusSeconds(Math.max(5, expiresIn - 30));
            return accessToken;
        } finally {
            tokenLock.unlock();
        }
    }
}
