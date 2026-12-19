package tech.bprr.iam.application.internal;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.application.ApplicationEvents.ApplicationDecommissioned;
import tech.bprr.iam.application.ApplicationEvents.EntitlementDeactivated;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ClientRepresentation;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ClientScope;
import tech.bprr.iam.integration.keycloak.KeycloakModels.ProtocolMapper;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Service
@Transactional
public class ApplicationService implements ApplicationDirectory {

    private static final java.util.regex.Pattern CLIENT_ID = java.util.regex.Pattern.compile(
            "^[a-z0-9][a-z0-9-]{2,62}$");
    private static final java.util.regex.Pattern SCOPE = java.util.regex.Pattern.compile(
            "^[a-z][a-z0-9:._-]{2,99}$");

    public record ClientCredentials(String clientId, String clientSecret) {
    }

    private final ApplicationRepository apps;
    private final ClientRepository clients;
    private final ApiResourceRepository resources;
    private final ApiScopeRepository scopes;
    private final EntitlementRepository entitlements;
    private final IdentityDirectory identities;
    private final KeycloakAdminClient keycloak;
    private final KeycloakProperties kcProps;
    private final TenantRegistry tenants;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final JdbcTemplate jdbc;

    ApplicationService(ApplicationRepository apps, ClientRepository clients, ApiResourceRepository resources,
                       ApiScopeRepository scopes, EntitlementRepository entitlements, IdentityDirectory identities,
                       KeycloakAdminClient keycloak, KeycloakProperties kcProps, TenantRegistry tenants,
                       AuditLog audit, ApplicationEventPublisher events, JdbcTemplate jdbc) {
        this.apps = apps;
        this.clients = clients;
        this.resources = resources;
        this.scopes = scopes;
        this.entitlements = entitlements;
        this.identities = identities;
        this.keycloak = keycloak;
        this.kcProps = kcProps;
        this.tenants = tenants;
        this.audit = audit;
        this.events = events;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ directory API

    @Override
    @Transactional(readOnly = true)
    public Optional<ApplicationSummary> find(UUID applicationId) {
        return apps.findById(applicationId).map(Application::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public ApplicationSummary require(UUID applicationId) {
        return load(applicationId).toSummary();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EntitlementSummary> findEntitlement(UUID entitlementId) {
        return entitlements.findById(entitlementId).map(Entitlement::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EntitlementSummary> entitlements(Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : entitlements.findByIdIn(ids).stream().map(Entitlement::toSummary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EntitlementSummary> entitlementsOf(UUID applicationId) {
        return entitlements.findByApplicationIdOrderByDisplayName(applicationId).stream()
                .map(Entitlement::toSummary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> serviceIdentityForClient(String externalClientId) {
        return clients.findByExternalClientId(externalClientId).map(ApplicationClient::getServiceIdentityId);
    }

    // ------------------------------------------------------------------ catalog

    @Transactional(readOnly = true)
    public Page<Application> list(String q, UUID ownerId, Pageable pageable) {
        if (ownerId != null) {
            return apps.findByOwnerIdentityId(ownerId, pageable);
        }
        return q == null || q.isBlank() ? apps.findAll(pageable) : apps.search(q.trim(), pageable);
    }

    @Transactional(readOnly = true)
    public Application get(UUID id) {
        return load(id);
    }

    public Application register(String name, String description, UUID ownerId, Application.Protocol protocol,
                                Application.Type type) {
        if (apps.existsByName(name)) {
            throw ApiException.conflict("application_exists", "An application with this name already exists");
        }
        requireActiveOwner(ownerId);
        Application app = apps.save(new Application(name, description, ownerId, protocol, type));
        audit.record(AuditEntry.of("application.registered", "application", app.getId()).detail("name", name)
                .detail("protocol", protocol).detail("owner", ownerId).build());
        return app;
    }

    public Application update(UUID id, String description, UUID ownerId, Application.RiskTier tier,
                              String classification, String homeUrl) {
        Application app = load(id);
        UUID previousOwner = app.getOwnerIdentityId();
        if (ownerId != null) {
            requireActiveOwner(ownerId);
        }
        app.update(description, ownerId, tier, classification, homeUrl);
        audit.record(AuditEntry.of("application.updated", "application", id)
                .change("owner", previousOwner, app.getOwnerIdentityId()).detail("riskTier", tier).build());
        return app;
    }

    public Application transition(UUID id, Application.Status target, String reason) {
        Application app = load(id);
        Application.Status previous = app.transition(target);
        String realm = realm();
        if (target == Application.Status.DECOMMISSIONED) {
            for (ApplicationClient c : clients.findByApplicationId(id)) {
                setClientEnabled(realm, c, false);
                if (c.getServiceIdentityId() != null) {
                    identities.find(c.getServiceIdentityId())
                            .filter(s -> s.status() != LifecycleStatus.TERMINATED)
                            .ifPresent(s -> identities.changeStatus(s.id(), LifecycleStatus.TERMINATED,
                                    "application decommissioned"));
                }
            }
            entitlements.findByApplicationIdOrderByDisplayName(id).forEach(Entitlement::deactivate);
            events.publishEvent(new ApplicationDecommissioned(TenantContext.require(), id));
        }
        audit.record(AuditEntry.of("application.status_changed", "application", id).change("status", previous, target)
                .reason(reason).build());
        return app;
    }

    // ------------------------------------------------------------------ OAuth clients

    @Transactional(readOnly = true)
    public List<ApplicationClient> clientsOf(UUID applicationId) {
        load(applicationId);
        return clients.findByApplicationId(applicationId);
    }

    /** Registers a client in Keycloak; returns the secret once for confidential/M2M clients. */
    public Map.Entry<ApplicationClient, ClientCredentials> createClient(UUID applicationId, String clientId,
                                                                        ApplicationClient.ClientType type,
                                                                        List<String> redirectUris,
                                                                        List<String> webOrigins,
                                                                        List<String> postLogoutUris) {
        Application app = load(applicationId);
        app.requireNotDecommissioned();
        String cid = clientId.trim().toLowerCase(Locale.ROOT);
        if (!CLIENT_ID.matcher(cid).matches()) {
            throw ApiException.badRequest("invalid_client_id", "Client id must be 3-63 lowercase letters, digits or -");
        }
        if (cid.startsWith("bprr-") || cid.equals("account") || cid.equals("admin-cli") || cid.startsWith("realm-")
                || cid.equals("broker") || cid.equals("security-admin-console")) {
            throw ApiException.badRequest("reserved_client_id", "This client id is reserved");
        }
        if (clients.existsByExternalClientId(cid)) {
            throw ApiException.conflict("client_exists", "Client id already in use");
        }
        boolean loopback = tenants.require(TenantContext.require()).policy().allowLocalhostRedirects();
        List<String> redirects = redirectUris == null ? List.of() : redirectUris;
        List<String> origins = webOrigins == null ? List.of() : webOrigins;
        List<String> logout = postLogoutUris == null ? List.of() : postLogoutUris;
        if (type == ApplicationClient.ClientType.MACHINE_TO_MACHINE) {
            if (!redirects.isEmpty() || !origins.isEmpty()) {
                throw ApiException.badRequest("invalid_client", "Machine-to-machine clients have no redirect URIs");
            }
        } else {
            if (redirects.isEmpty()) {
                throw ApiException.badRequest("redirect_required", "At least one redirect URI is required");
            }
            RedirectUriPolicy.validateRedirects(redirects, app.getAppType(), loopback);
            RedirectUriPolicy.validateRedirects(logout, app.getAppType(), loopback);
            RedirectUriPolicy.validateOrigins(origins, loopback);
        }
        if (type == ApplicationClient.ClientType.PUBLIC && app.getAppType() == Application.Type.WEB) {
            throw ApiException.rule("confidential_required", "Server-side web applications must use confidential"
                    + " clients");
        }

        String realm = realm();
        ClientRepresentation rep = representation(cid, app, type, redirects, origins, logout, true);
        String internalId = keycloak.createClient(realm, rep);
        try {
            keycloak.addClientProtocolMapper(realm, internalId, new ProtocolMapper(null, "bprr-tenant-id",
                    "openid-connect", "oidc-hardcoded-claim-mapper", Map.of("claim.name", "tenant_id",
                    "claim.value", TenantContext.require().toString(), "jsonType.label", "String",
                    "access.token.claim", "true", "id.token.claim", "true", "introspection.token.claim", "true")));
            ApplicationClient client = clients.save(new ApplicationClient(applicationId, cid, internalId, type,
                    redirects, origins, logout));
            String secret = null;
            if (type != ApplicationClient.ClientType.PUBLIC) {
                secret = keycloak.regenerateClientSecret(realm, internalId);
            }
            if (type == ApplicationClient.ClientType.MACHINE_TO_MACHINE) {
                var saUser = keycloak.serviceAccountUser(realm, internalId);
                var identity = identities.create(new CreateIdentity(IdentityType.SERVICE_ACCOUNT,
                        "svc-" + cid, null, null, app.getName() + " (" + cid + ")", null, null, null, null,
                        LifecycleStatus.ACTIVE, Map.of("applicationId", applicationId.toString(), "clientId", cid),
                        Map.of("EXTERNAL_ID", "client:" + cid)));
                identities.linkExternalSubject(identity.id(), saUser.id());
                client.setServiceIdentityId(identity.id());
            }
            audit.record(AuditEntry.of("application.client_created", "application_client", client.getId())
                    .detail("applicationId", applicationId).detail("clientId", cid).detail("clientType", type)
                    .detail("redirectUris", redirects).build());
            return Map.entry(client, new ClientCredentials(cid, secret));
        } catch (RuntimeException e) {
            try {
                keycloak.deleteClient(realm, internalId);
            } catch (RuntimeException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    public ApplicationClient updateClientUris(UUID applicationId, UUID clientId, List<String> redirects,
                                              List<String> origins, List<String> logout) {
        Application app = load(applicationId);
        app.requireNotDecommissioned();
        ApplicationClient client = loadClient(applicationId, clientId);
        if (client.getClientType() == ApplicationClient.ClientType.MACHINE_TO_MACHINE) {
            throw ApiException.rule("invalid_client", "Machine-to-machine clients have no redirect URIs");
        }
        boolean loopback = tenants.require(TenantContext.require()).policy().allowLocalhostRedirects();
        RedirectUriPolicy.validateRedirects(redirects, app.getAppType(), loopback);
        RedirectUriPolicy.validateRedirects(logout, app.getAppType(), loopback);
        RedirectUriPolicy.validateOrigins(origins, loopback);
        if (redirects.isEmpty()) {
            throw ApiException.badRequest("redirect_required", "At least one redirect URI is required");
        }
        List<String> before = List.copyOf(client.getRedirectUris());
        client.updateUris(redirects, origins, logout);
        String realm = realm();
        ClientRepresentation current = keycloak.getClient(realm, client.getKeycloakInternalId());
        Map<String, String> attrs = new HashMap<>(current.attributes() == null ? Map.of() : current.attributes());
        attrs.put("post.logout.redirect.uris", String.join("##", logout));
        keycloak.updateClient(realm, client.getKeycloakInternalId(), new ClientRepresentation(current.id(),
                current.clientId(), current.name(), current.description(), current.enabled(), current.publicClient(),
                current.bearerOnly(), current.standardFlowEnabled(), current.implicitFlowEnabled(),
                current.directAccessGrantsEnabled(), current.serviceAccountsEnabled(), current.frontchannelLogout(),
                current.protocol(), redirects, origins, current.rootUrl(), current.baseUrl(), attrs, null, null,
                null));
        audit.record(AuditEntry.of("application.client_uris_changed", "application_client", clientId)
                .change("redirectUris", before, redirects).build());
        return client;
    }

    public ClientCredentials rotateSecret(UUID applicationId, UUID clientId) {
        load(applicationId).requireNotDecommissioned();
        ApplicationClient client = loadClient(applicationId, clientId);
        if (client.getClientType() == ApplicationClient.ClientType.PUBLIC) {
            throw ApiException.rule("public_client", "Public clients have no secret");
        }
        String secret = keycloak.regenerateClientSecret(realm(), client.getKeycloakInternalId());
        client.secretRotated();
        audit.record(AuditEntry.of("application.client_secret_rotated", "application_client", clientId)
                .detail("clientId", client.getExternalClientId()).build());
        return new ClientCredentials(client.getExternalClientId(), secret);
    }

    public ApplicationClient setClientEnabled(UUID applicationId, UUID clientId, boolean enabled) {
        if (enabled) {
            load(applicationId).requireNotDecommissioned();
        }
        ApplicationClient client = loadClient(applicationId, clientId);
        setClientEnabled(realm(), client, enabled);
        audit.record(AuditEntry.of(enabled ? "application.client_enabled" : "application.client_disabled",
                "application_client", clientId).build());
        return client;
    }

    private void setClientEnabled(String realm, ApplicationClient client, boolean enabled) {
        ClientRepresentation current = keycloak.getClient(realm, client.getKeycloakInternalId());
        keycloak.updateClient(realm, client.getKeycloakInternalId(), new ClientRepresentation(current.id(),
                current.clientId(), null, null, enabled, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null));
        client.setEnabled(enabled);
    }

    // ------------------------------------------------------------------ APIs and scopes

    @Transactional(readOnly = true)
    public List<ApiResource> apiResourcesOf(UUID applicationId) {
        return resources.findByApplicationId(applicationId);
    }

    @Transactional(readOnly = true)
    public List<ApiScope> scopesOf(Collection<UUID> resourceIds) {
        return resourceIds.isEmpty() ? List.of() : scopes.findByApiResourceIdIn(resourceIds);
    }

    public ApiResource registerApi(UUID applicationId, String audience, String description) {
        load(applicationId).requireNotDecommissioned();
        String aud = audience.trim();
        if (!aud.matches("^[A-Za-z0-9:/._-]{3,200}$")) {
            throw ApiException.badRequest("invalid_audience", "Audience must be 3-200 URL-safe characters");
        }
        if (aud.equals(kcProps.apiAudience()) || resources.existsByAudience(aud)) {
            throw ApiException.conflict("audience_exists", "Audience already registered");
        }
        ApiResource r = resources.save(new ApiResource(applicationId, aud, description));
        audit.record(AuditEntry.of("application.api_registered", "api_resource", r.getId()).detail("audience", aud)
                .build());
        return r;
    }

    public ApiScope addScope(UUID applicationId, UUID resourceId, String name, String description) {
        load(applicationId).requireNotDecommissioned();
        ApiResource resource = resources.findById(resourceId).filter(r -> r.getApplicationId().equals(applicationId))
                .orElseThrow(() -> ApiException.notFound("API resource", resourceId));
        if (!SCOPE.matcher(name).matches()) {
            throw ApiException.badRequest("invalid_scope", "Scope names are 3-100 chars: a-z 0-9 : . _ -");
        }
        if (scopes.existsByName(name) || List.of("openid", "profile", "email", "roles", "offline_access", "address",
                "phone", "web-origins", "acr", "basic", "microprofile-jwt").contains(name)) {
            throw ApiException.conflict("scope_exists", "Scope name already in use");
        }
        String realm = realm();
        String kcScopeId = keycloak.createClientScope(realm, new ClientScope(null, name, description,
                "openid-connect", Map.of("include.in.token.scope", "true", "display.on.consent.screen", "true",
                "consent.screen.text", description == null ? name : description),
                List.of(new ProtocolMapper(null, "audience-" + resource.getAudience().replaceAll("[^A-Za-z0-9]", "-"),
                        "openid-connect", "oidc-audience-mapper", Map.of("included.custom.audience",
                        resource.getAudience(), "access.token.claim", "true", "id.token.claim", "false")))));
        ApiScope scope = scopes.save(new ApiScope(resourceId, name, description, kcScopeId));
        audit.record(AuditEntry.of("application.scope_created", "api_scope", scope.getId()).detail("name", name)
                .build());
        return scope;
    }

    public void grantScope(UUID applicationId, UUID clientId, UUID scopeId) {
        ApplicationClient client = loadClient(applicationId, clientId);
        ApiScope scope = scopes.findById(scopeId).orElseThrow(() -> ApiException.notFound("Scope", scopeId));
        keycloak.addOptionalClientScope(realm(), client.getKeycloakInternalId(), scope.getKeycloakScopeId());
        jdbc.update("INSERT INTO application.client_scope_grant (client_id, scope_id) VALUES (?,?) ON CONFLICT DO NOTHING",
                clientId, scopeId);
        audit.record(AuditEntry.of("application.scope_granted", "application_client", clientId)
                .detail("scope", scope.getName()).build());
    }

    public void revokeScope(UUID applicationId, UUID clientId, UUID scopeId) {
        ApplicationClient client = loadClient(applicationId, clientId);
        ApiScope scope = scopes.findById(scopeId).orElseThrow(() -> ApiException.notFound("Scope", scopeId));
        keycloak.removeOptionalClientScope(realm(), client.getKeycloakInternalId(), scope.getKeycloakScopeId());
        jdbc.update("DELETE FROM application.client_scope_grant WHERE client_id = ? AND scope_id = ?", clientId,
                scopeId);
        audit.record(AuditEntry.of("application.scope_revoked", "application_client", clientId)
                .detail("scope", scope.getName()).build());
    }

    @Transactional(readOnly = true)
    public List<UUID> grantedScopes(UUID clientId) {
        return jdbc.queryForList("SELECT scope_id FROM application.client_scope_grant WHERE client_id = ?", UUID.class,
                clientId);
    }

    // ------------------------------------------------------------------ entitlements

    public Entitlement addEntitlement(UUID applicationId, String externalKey, String displayName, String description,
                                      boolean privileged) {
        load(applicationId).requireNotDecommissioned();
        if (entitlements.existsByApplicationIdAndExternalKey(applicationId, externalKey)) {
            throw ApiException.conflict("entitlement_exists", "Entitlement key already exists for this application");
        }
        Entitlement e = entitlements.save(new Entitlement(applicationId, externalKey, displayName, description,
                privileged));
        audit.record(AuditEntry.of("application.entitlement_created", "entitlement", e.getId())
                .detail("applicationId", applicationId).detail("externalKey", externalKey)
                .detail("privileged", privileged).build());
        return e;
    }

    public Entitlement updateEntitlement(UUID applicationId, UUID entitlementId, String displayName,
                                         String description, Boolean privileged) {
        Entitlement e = loadEntitlement(applicationId, entitlementId);
        boolean before = e.isPrivileged();
        e.update(displayName, description, privileged);
        audit.record(AuditEntry.of("application.entitlement_updated", "entitlement", entitlementId)
                .change("privileged", before, e.isPrivileged()).build());
        return e;
    }

    public void deactivateEntitlement(UUID applicationId, UUID entitlementId) {
        Entitlement e = loadEntitlement(applicationId, entitlementId);
        e.deactivate();
        audit.record(AuditEntry.of("application.entitlement_deactivated", "entitlement", entitlementId).build());
        events.publishEvent(new EntitlementDeactivated(TenantContext.require(), applicationId, entitlementId));
    }

    @Transactional(readOnly = true)
    public List<ApplicationClient> clientsWithSecretsOlderThan(int days) {
        return clients.findSecretsOlderThan(Instant.now().minus(days, ChronoUnit.DAYS));
    }

    // ------------------------------------------------------------------ helpers

    private ClientRepresentation representation(String cid, Application app, ApplicationClient.ClientType type,
                                                List<String> redirects, List<String> origins, List<String> logout,
                                                boolean enabled) {
        boolean m2m = type == ApplicationClient.ClientType.MACHINE_TO_MACHINE;
        Map<String, String> attrs = new HashMap<>();
        if (!m2m) {
            attrs.put("pkce.code.challenge.method", "S256");
            attrs.put("post.logout.redirect.uris", String.join("##", logout));
        }
        attrs.put("use.refresh.tokens", m2m ? "false" : "true");
        attrs.put("client_credentials.use_refresh_token", "false");
        attrs.put("oauth2.device.authorization.grant.enabled", "false");
        String protocol = app.getProtocol() == Application.Protocol.SAML ? "saml" : "openid-connect";
        return new ClientRepresentation(null, cid, app.getName(), app.getDescription(), enabled,
                type == ApplicationClient.ClientType.PUBLIC, false, !m2m, false, false, m2m, true, protocol,
                new ArrayList<>(redirects), new ArrayList<>(origins), null, app.getHomeUrl(), attrs, null, null, null);
    }

    private void requireActiveOwner(UUID ownerId) {
        var owner = identities.find(ownerId).orElseThrow(() -> ApiException.badRequest("invalid_owner",
                "Owner identity not found"));
        if (owner.status() != LifecycleStatus.ACTIVE) {
            throw ApiException.rule("invalid_owner", "Application owner must be an active identity");
        }
    }

    private Application load(UUID id) {
        return apps.findById(id).orElseThrow(() -> ApiException.notFound("Application", id));
    }

    private ApplicationClient loadClient(UUID applicationId, UUID clientId) {
        return clients.findByIdAndApplicationId(clientId, applicationId)
                .orElseThrow(() -> ApiException.notFound("Client", clientId));
    }

    private Entitlement loadEntitlement(UUID applicationId, UUID entitlementId) {
        return entitlements.findById(entitlementId).filter(e -> e.getApplicationId().equals(applicationId))
                .orElseThrow(() -> ApiException.notFound("Entitlement", entitlementId));
    }

    private String realm() {
        return tenants.require(TenantContext.require()).realm();
    }

    public String issuer() {
        return kcProps.issuerFor(realm());
    }
}
