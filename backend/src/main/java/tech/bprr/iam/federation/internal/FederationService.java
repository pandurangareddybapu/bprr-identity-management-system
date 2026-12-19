package tech.bprr.iam.federation.internal;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakModels.Component;
import tech.bprr.iam.integration.keycloak.KeycloakModels.IdentityProvider;
import tech.bprr.iam.integration.keycloak.KeycloakModels.IdentityProviderMapper;
import tech.bprr.iam.integration.keycloak.KeycloakModels.SyncResult;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Service
@Transactional
public class FederationService {

    private static final java.util.regex.Pattern ALIAS = java.util.regex.Pattern.compile("^[a-z][a-z0-9-]{2,39}$");

    private final IdpRepository idps;
    private final DirectoryRepository directories;
    private final KeycloakAdminClient keycloak;
    private final TenantRegistry tenants;
    private final AuditLog audit;
    private final RestClient discovery;

    FederationService(IdpRepository idps, DirectoryRepository directories, KeycloakAdminClient keycloak,
                      TenantRegistry tenants, AuditLog audit, RestClient.Builder builder) {
        this.idps = idps;
        this.directories = directories;
        this.keycloak = keycloak;
        this.tenants = tenants;
        this.audit = audit;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(Duration.ofSeconds(5));
        rf.setReadTimeout(Duration.ofSeconds(10));
        this.discovery = builder.clone().requestFactory(rf).build();
    }

    // ------------------------------------------------------------------ identity providers

    @Transactional(readOnly = true)
    public List<IdentityProviderConfig> listIdps() {
        return idps.findAll();
    }

    /** Adds an OIDC provider after validating its discovery document; the client secret goes only to Keycloak. */
    @SuppressWarnings("unchecked")
    public IdentityProviderConfig addOidc(String alias, String displayName, String issuer, String clientId,
                                          String clientSecret, List<String> homeDomains, Map<String, String> mappings,
                                          String syncMode, boolean trustEmail) {
        validateAlias(alias);
        requireHttps(issuer);
        String wellKnown = issuer.replaceAll("/+$", "") + "/.well-known/openid-configuration";
        Map<String, Object> doc;
        try {
            doc = discovery.get().uri(wellKnown).retrieve().body(Map.class);
        } catch (RestClientException e) {
            throw ApiException.badRequest("discovery_failed", "Could not load OIDC discovery document from issuer");
        }
        if (doc == null || !issuer.replaceAll("/+$", "").equals(String.valueOf(doc.get("issuer")).replaceAll("/+$", ""))) {
            throw ApiException.badRequest("issuer_mismatch", "Discovery issuer does not match the configured issuer");
        }
        Map<String, String> config = new LinkedHashMap<>();
        config.put("issuer", String.valueOf(doc.get("issuer")));
        config.put("authorizationUrl", String.valueOf(doc.get("authorization_endpoint")));
        config.put("tokenUrl", String.valueOf(doc.get("token_endpoint")));
        if (doc.get("userinfo_endpoint") != null) {
            config.put("userInfoUrl", String.valueOf(doc.get("userinfo_endpoint")));
        }
        if (doc.get("end_session_endpoint") != null) {
            config.put("logoutUrl", String.valueOf(doc.get("end_session_endpoint")));
        }
        config.put("jwksUrl", String.valueOf(doc.get("jwks_uri")));
        config.put("useJwksUrl", "true");
        config.put("validateSignature", "true");
        config.put("pkceEnabled", "true");
        config.put("pkceMethod", "S256");
        config.put("clientId", clientId);
        config.put("clientSecret", clientSecret);
        config.put("clientAuthMethod", "client_secret_post");
        config.put("defaultScope", "openid email profile");
        config.put("syncMode", syncMode == null ? "FORCE" : syncMode);
        config.put("backchannelSupported", "true");
        String realm = realm();
        keycloak.createIdentityProvider(realm, new IdentityProvider(alias, displayName, "oidc", true, trustEmail,
                false, "first broker login", config));
        IdentityProviderConfig saved = idps.save(new IdentityProviderConfig(alias, IdentityProviderConfig.Protocol.OIDC,
                displayName, wellKnown, config.get("issuer"), clientId, normaliseDomains(homeDomains), mappings,
                syncMode, trustEmail));
        applyMappers(realm, saved);
        audit.record(AuditEntry.of("federation.idp_added", "identity_provider", saved.getId()).detail("alias", alias)
                .detail("protocol", "OIDC").detail("issuer", issuer).build());
        return saved;
    }

    /** Adds a SAML 2.0 provider from its metadata URL (parsed by Keycloak). Signed assertions are required. */
    public IdentityProviderConfig addSaml(String alias, String displayName, String metadataUrl,
                                          List<String> homeDomains, Map<String, String> mappings, String syncMode,
                                          boolean trustEmail) {
        validateAlias(alias);
        requireHttps(metadataUrl);
        String realm = realm();
        Map<String, String> config = new HashMap<>(keycloak.importIdentityProviderConfig(realm, "saml", metadataUrl));
        config.put("validateSignature", "true");
        config.put("wantAssertionsSigned", "true");
        config.put("wantAuthnRequestsSigned", "true");
        config.put("postBindingResponse", "true");
        config.put("postBindingAuthnRequest", "true");
        config.put("principalType", "SUBJECT");
        config.put("nameIDPolicyFormat", "urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress");
        config.put("syncMode", syncMode == null ? "FORCE" : syncMode);
        keycloak.createIdentityProvider(realm, new IdentityProvider(alias, displayName, "saml", true, trustEmail,
                false, "first broker login", config));
        IdentityProviderConfig saved = idps.save(new IdentityProviderConfig(alias, IdentityProviderConfig.Protocol.SAML,
                displayName, metadataUrl, config.get("idpEntityId"), null, normaliseDomains(homeDomains), mappings,
                syncMode, trustEmail));
        applyMappers(realm, saved);
        audit.record(AuditEntry.of("federation.idp_added", "identity_provider", saved.getId()).detail("alias", alias)
                .detail("protocol", "SAML").detail("metadataUrl", metadataUrl).build());
        return saved;
    }

    public IdentityProviderConfig updateIdp(UUID id, String displayName, Boolean enabled, List<String> homeDomains,
                                            Map<String, String> mappings) {
        IdentityProviderConfig c = idps.findById(id).orElseThrow(() -> ApiException.notFound("Identity provider", id));
        c.update(displayName, enabled, homeDomains == null ? null : normaliseDomains(homeDomains), mappings);
        String realm = realm();
        if (displayName != null || enabled != null) {
            keycloak.updateIdentityProvider(realm, c.getAlias(), new IdentityProvider(c.getAlias(), c.getDisplayName(),
                    null, c.isEnabled(), null, null, null, null));
        }
        if (mappings != null) {
            applyMappers(realm, c);
        }
        audit.record(AuditEntry.of("federation.idp_updated", "identity_provider", id).detail("enabled", enabled)
                .build());
        return c;
    }

    public void removeIdp(UUID id) {
        IdentityProviderConfig c = idps.findById(id).orElseThrow(() -> ApiException.notFound("Identity provider", id));
        try {
            keycloak.deleteIdentityProvider(realm(), c.getAlias());
        } catch (ApiException e) {
            if (e.status().value() != 404) {
                throw e;
            }
        }
        idps.delete(c);
        audit.record(AuditEntry.of("federation.idp_removed", "identity_provider", id).detail("alias", c.getAlias())
                .build());
    }

    private void applyMappers(String realm, IdentityProviderConfig c) {
        for (IdentityProviderMapper existing : keycloak.identityProviderMappers(realm, c.getAlias())) {
            if (existing.name() != null && existing.name().startsWith("bprr-")) {
                keycloak.deleteIdentityProviderMapper(realm, c.getAlias(), existing.id());
            }
        }
        c.getClaimMappings().forEach((claim, userAttribute) -> {
            Map<String, String> config = c.getProtocol() == IdentityProviderConfig.Protocol.OIDC
                    ? Map.of("claim", claim, "user.attribute", userAttribute, "syncMode", "INHERIT")
                    : Map.of("attribute.name", claim, "user.attribute", userAttribute, "syncMode", "INHERIT");
            keycloak.createIdentityProviderMapper(realm, c.getAlias(), new IdentityProviderMapper(null,
                    "bprr-" + userAttribute, c.getAlias(), c.getProtocol() == IdentityProviderConfig.Protocol.OIDC
                    ? "oidc-user-attribute-idp-mapper" : "saml-user-attribute-idp-mapper", config));
        });
    }

    /** Home-realm discovery: picks the IdP whose verified home domain matches the user's email domain. */
    @Transactional(readOnly = true)
    public Optional<String> idpHint(String tenantSlug, String email) {
        if (email == null || !email.contains("@")) {
            return Optional.empty();
        }
        String domain = email.substring(email.indexOf('@') + 1).toLowerCase(Locale.ROOT);
        return tenants.findBySlug(tenantSlug).filter(TenantRegistry.TenantInfo::active).flatMap(t ->
                TenantContext.callAs(t.id(), () -> idps.findByEnabledTrue().stream()
                        .filter(i -> i.getHomeDomains().contains(domain)).map(IdentityProviderConfig::getAlias)
                        .findFirst()));
    }

    // ------------------------------------------------------------------ directories

    @Transactional(readOnly = true)
    public List<DirectoryConnection> listDirectories() {
        return directories.findAll();
    }

    public DirectoryConnection addDirectory(String name, DirectoryConnection.Vendor vendor, String url, String usersDn,
                                            String groupsDn, String bindDn, String bindCredential,
                                            DirectoryConnection.EditMode editMode, int fullSync, int changedSync) {
        if (directories.existsByName(name)) {
            throw ApiException.conflict("directory_exists", "Directory name already in use");
        }
        URI uri = URI.create(url);
        boolean startTls = "ldap".equals(uri.getScheme());
        if (!"ldaps".equals(uri.getScheme()) && !startTls) {
            throw ApiException.badRequest("invalid_url", "Use ldaps:// or ldap:// (StartTLS is then enforced)");
        }
        String realm = realm();
        Map<String, String> test = new LinkedHashMap<>();
        test.put("action", "testAuthentication");
        test.put("connectionUrl", url);
        test.put("bindDn", bindDn);
        test.put("bindCredential", bindCredential);
        test.put("useTruststoreSpi", "always");
        test.put("startTls", String.valueOf(startTls));
        test.put("authType", "simple");
        keycloak.testLdapConnection(realm, test);
        String realmId = keycloak.realmId(realm);
        Map<String, List<String>> config = new LinkedHashMap<>();
        config.put("enabled", List.of("true"));
        config.put("priority", List.of("0"));
        config.put("vendor", List.of(switch (vendor) {
            case FREEIPA -> "rhds";
            case OPENLDAP -> "other";
            case ACTIVE_DIRECTORY -> "ad";
        }));
        config.put("connectionUrl", List.of(url));
        config.put("startTls", List.of(String.valueOf(startTls)));
        config.put("useTruststoreSpi", List.of("always"));
        config.put("connectionPooling", List.of("true"));
        config.put("usersDn", List.of(usersDn));
        config.put("bindDn", List.of(bindDn));
        config.put("bindCredential", List.of(bindCredential));
        config.put("authType", List.of("simple"));
        config.put("editMode", List.of(editMode.name()));
        config.put("searchScope", List.of("2"));
        config.put("pagination", List.of("true"));
        config.put("importEnabled", List.of("true"));
        config.put("syncRegistrations", List.of("false"));
        config.put("trustEmail", List.of("false"));
        config.put("fullSyncPeriod", List.of(String.valueOf(fullSync)));
        config.put("changedSyncPeriod", List.of(String.valueOf(changedSync)));
        switch (vendor) {
            case FREEIPA -> {
                config.put("usernameLDAPAttribute", List.of("uid"));
                config.put("rdnLDAPAttribute", List.of("uid"));
                config.put("uuidLDAPAttribute", List.of("ipaUniqueID"));
                config.put("userObjectClasses", List.of("inetOrgPerson, organizationalPerson"));
            }
            case OPENLDAP -> {
                config.put("usernameLDAPAttribute", List.of("uid"));
                config.put("rdnLDAPAttribute", List.of("uid"));
                config.put("uuidLDAPAttribute", List.of("entryUUID"));
                config.put("userObjectClasses", List.of("inetOrgPerson, organizationalPerson"));
            }
            case ACTIVE_DIRECTORY -> {
                config.put("usernameLDAPAttribute", List.of("sAMAccountName"));
                config.put("rdnLDAPAttribute", List.of("cn"));
                config.put("uuidLDAPAttribute", List.of("objectGUID"));
                config.put("userObjectClasses", List.of("person, organizationalPerson, user"));
            }
        }
        String componentId = keycloak.createComponent(realm, new Component(null, name, "ldap",
                "org.keycloak.storage.UserStorageProvider", realmId, config));
        String mapperId = null;
        try {
            if (groupsDn != null && !groupsDn.isBlank()) {
                Map<String, List<String>> g = new LinkedHashMap<>();
                g.put("groups.dn", List.of(groupsDn));
                g.put("group.name.ldap.attribute", List.of("cn"));
                g.put("group.object.classes", List.of(vendor == DirectoryConnection.Vendor.ACTIVE_DIRECTORY
                        ? "group" : "groupOfNames"));
                g.put("membership.ldap.attribute", List.of("member"));
                g.put("membership.attribute.type", List.of("DN"));
                g.put("membership.user.ldap.attribute", List.of("uid"));
                g.put("mode", List.of("READ_ONLY"));
                g.put("user.roles.retrieve.strategy", List.of("LOAD_GROUPS_BY_MEMBER_ATTRIBUTE"));
                g.put("preserve.group.inheritance", List.of("false"));
                g.put("drop.non.existing.groups.during.sync", List.of("false"));
                mapperId = keycloak.createComponent(realm, new Component(null, "groups", "group-ldap-mapper",
                        "org.keycloak.storage.ldap.mappers.LDAPStorageMapper", componentId, g));
            }
        } catch (RuntimeException e) {
            keycloak.deleteComponent(realm, componentId);
            throw e;
        }
        DirectoryConnection d = directories.save(new DirectoryConnection(name, vendor, url, usersDn, groupsDn, bindDn,
                editMode, componentId, mapperId, fullSync, changedSync));
        audit.record(AuditEntry.of("federation.directory_added", "directory_connection", d.getId())
                .detail("name", name).detail("vendor", vendor).detail("url", url).detail("editMode", editMode).build());
        return d;
    }

    public DirectoryConnection sync(UUID id, boolean full) {
        DirectoryConnection d = directories.findById(id).orElseThrow(() -> ApiException.notFound("Directory", id));
        SyncResult r = keycloak.syncUserStorage(realm(), d.getKeycloakComponentId(), full);
        Map<String, Object> result = new LinkedHashMap<>();
        if (r != null) {
            result.put("added", r.added());
            result.put("updated", r.updated());
            result.put("removed", r.removed());
            result.put("failed", r.failed());
            result.put("status", r.status());
        }
        d.synced(result);
        audit.record(AuditEntry.of("federation.directory_synced", "directory_connection", id).detail("full", full)
                .detail("result", result).build());
        return d;
    }

    public void removeDirectory(UUID id) {
        DirectoryConnection d = directories.findById(id).orElseThrow(() -> ApiException.notFound("Directory", id));
        try {
            keycloak.deleteComponent(realm(), d.getKeycloakComponentId());
        } catch (ApiException e) {
            if (e.status().value() != 404) {
                throw e;
            }
        }
        directories.delete(d);
        audit.record(AuditEntry.of("federation.directory_removed", "directory_connection", id).build());
    }

    // ------------------------------------------------------------------ helpers

    private String realm() {
        return tenants.require(TenantContext.require()).realm();
    }

    private static void validateAlias(String alias) {
        if (alias == null || !ALIAS.matcher(alias).matches()) {
            throw ApiException.badRequest("invalid_alias", "Alias must be 3-40 lowercase letters, digits or -");
        }
    }

    private static void requireHttps(String url) {
        try {
            URI u = URI.create(url);
            if (!"https".equals(u.getScheme()) || u.getHost() == null) {
                throw ApiException.badRequest("insecure_url", "Federation endpoints must use https");
            }
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid_url", "Invalid URL");
        }
    }

    private static List<String> normaliseDomains(List<String> domains) {
        List<String> out = new ArrayList<>();
        if (domains != null) {
            domains.forEach(d -> out.add(d.trim().toLowerCase(Locale.ROOT)));
        }
        return out;
    }
}
