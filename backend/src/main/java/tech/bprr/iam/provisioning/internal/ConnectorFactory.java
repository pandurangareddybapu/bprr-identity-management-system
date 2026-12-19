package tech.bprr.iam.provisioning.internal;

import com.unboundid.ldap.sdk.LDAPConnection;
import com.unboundid.ldap.sdk.LDAPConnectionOptions;
import com.unboundid.ldap.sdk.LDAPConnectionPool;
import com.unboundid.ldap.sdk.LDAPException;
import com.unboundid.util.ssl.SSLUtil;
import com.unboundid.util.ssl.TrustStoreTrustManager;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.integration.secrets.SecretCipher;
import tech.bprr.iam.provisioning.connector.ConnectorException;
import tech.bprr.iam.provisioning.connector.HttpSupport;
import tech.bprr.iam.provisioning.connector.LdapTargetConnector;
import tech.bprr.iam.provisioning.connector.MidPointTargetConnector;
import tech.bprr.iam.provisioning.connector.ScimTargetConnector;
import tech.bprr.iam.provisioning.connector.TargetConnector;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.json.Json;

/** Builds connector instances from configuration, decrypting credentials only for the duration of a call. */
@Component
class ConnectorFactory {

    static final Map<String, Function<IdentitySummary, Object>> SOURCES = Map.of(
            "username", IdentitySummary::username,
            "givenName", IdentitySummary::givenName,
            "familyName", i -> i.familyName() == null ? i.displayName() : i.familyName(),
            "displayName", IdentitySummary::displayName,
            "email", IdentitySummary::email,
            "phone", IdentitySummary::phone,
            "locale", IdentitySummary::locale,
            "identityId", i -> i.id().toString(),
            "identityType", i -> i.type().name());

    static final Map<Connector.Type, Map<String, String>> DEFAULT_MAPPINGS = Map.of(
            Connector.Type.SCIM2, ordered("userName", "username", "givenName", "givenName", "familyName",
                    "familyName", "displayName", "displayName", "email", "email", "phone", "phone",
                    "externalId", "identityId"),
            Connector.Type.LDAP, ordered("uid", "username", "cn", "displayName", "sn", "familyName", "givenName",
                    "givenName", "mail", "email", "telephoneNumber", "phone"),
            Connector.Type.MIDPOINT, ordered("name", "username", "givenName", "givenName", "familyName", "familyName",
                    "fullName", "displayName", "emailAddress", "email", "telephoneNumber", "phone"));

    private final RestClient.Builder rest;
    private final SecretCipher cipher;
    private final boolean allowInsecure;

    ConnectorFactory(RestClient.Builder rest, SecretCipher cipher,
                     @Value("${iam.provisioning.allow-insecure-endpoints:false}") boolean allowInsecure) {
        this.rest = rest;
        this.cipher = cipher;
        this.allowInsecure = allowInsecure;
    }

    void validateEndpoint(Connector.Type type, String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid_url", "Invalid connector URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme();
        boolean secure = type == Connector.Type.LDAP ? scheme.equals("ldaps") : scheme.equals("https");
        boolean plain = type == Connector.Type.LDAP ? scheme.equals("ldap") : scheme.equals("http");
        if (!secure && !(plain && allowInsecure)) {
            throw ApiException.badRequest("insecure_endpoint", type == Connector.Type.LDAP
                    ? "LDAP connectors must use ldaps://" : "Connector URL must use https://");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null) {
            throw ApiException.badRequest("invalid_url", "Connector URL needs a host and no embedded credentials");
        }
    }

    /** Encrypts {"username":..,"password":..} or {"token":..}. */
    String encrypt(Connector c, Map<String, String> credentials) {
        return cipher.encrypt(Json.write(credentials), c.cipherContext());
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> credentials(Connector c) {
        if (c.getEncryptedCredentials() == null) {
            return Map.of();
        }
        return Json.read(cipher.decrypt(c.getEncryptedCredentials(), c.cipherContext()), Map.class);
    }

    /** Runs {@code work} with a connected target; resources are always released. */
    <T> T with(Connector c, Function<TargetConnector, T> work) {
        Map<String, String> cred = credentials(c);
        return switch (c.getType()) {
            case SCIM2 -> work.apply(new ScimTargetConnector(HttpSupport.client(rest, c.getBaseUrl(), header(c, cred))));
            case MIDPOINT -> work.apply(new MidPointTargetConnector(HttpSupport.client(rest, c.getBaseUrl(),
                    header(c, cred))));
            case LDAP -> {
                try (LDAPConnectionPool pool = ldapPool(c, cred)) {
                    yield work.apply(new LdapTargetConnector(pool, ldapSettings(c)));
                }
            }
        };
    }

    Map<String, Object> mapAttributes(Connector c, IdentitySummary identity) {
        Map<String, String> mappings = c.getAttributeMappings().isEmpty() ? DEFAULT_MAPPINGS.get(c.getType())
                : c.getAttributeMappings();
        Map<String, Object> out = new LinkedHashMap<>();
        mappings.forEach((target, source) -> {
            if (source.startsWith("literal:")) {
                out.put(target, source.substring("literal:".length()));
            } else if (SOURCES.containsKey(source)) {
                out.put(target, SOURCES.get(source).apply(identity));
            }
        });
        return out;
    }

    static void validateMappings(Map<String, String> mappings) {
        if (mappings == null) {
            return;
        }
        mappings.forEach((target, source) -> {
            if (!target.matches("^[A-Za-z][A-Za-z0-9._:-]{0,99}$")) {
                throw ApiException.badRequest("invalid_mapping", "Invalid target attribute " + target);
            }
            if (!source.startsWith("literal:") && !SOURCES.containsKey(source)) {
                throw ApiException.badRequest("invalid_mapping", "Unknown source '" + source + "'; allowed: "
                        + SOURCES.keySet() + " or literal:<value>");
            }
        });
    }

    String userNameAttribute(Connector c) {
        return switch (c.getType()) {
            case SCIM2 -> "userName";
            case MIDPOINT -> "name";
            case LDAP -> ldapSettings(c).rdnAttribute();
        };
    }

    private String header(Connector c, Map<String, String> cred) {
        return switch (c.getAuthType()) {
            case BEARER -> cred.get("token") == null ? null : "Bearer " + cred.get("token");
            case BASIC -> cred.get("username") == null ? null : "Basic " + Base64.getEncoder().encodeToString(
                    (cred.get("username") + ":" + cred.get("password")).getBytes(StandardCharsets.UTF_8));
            case LDAP_SIMPLE_BIND -> null;
        };
    }

    @SuppressWarnings("unchecked")
    LdapTargetConnector.Settings ldapSettings(Connector c) {
        Map<String, Object> s = c.getSettings();
        Object oc = s.getOrDefault("objectClasses", List.of("top", "person", "organizationalPerson",
                "inetOrgPerson"));
        return new LdapTargetConnector.Settings((String) s.get("usersDn"),
                (String) s.getOrDefault("rdnAttribute", "uid"), (List<String>) oc,
                (String) s.getOrDefault("memberAttribute", "member"), (String) s.get("disableAttribute"),
                (String) s.getOrDefault("disableValue", "TRUE"), (String) s.get("enableValue"));
    }

    private LDAPConnectionPool ldapPool(Connector c, Map<String, String> cred) {
        URI uri = URI.create(c.getBaseUrl());
        boolean ssl = "ldaps".equals(uri.getScheme());
        int port = uri.getPort() > 0 ? uri.getPort() : ssl ? 636 : 389;
        LDAPConnectionOptions options = new LDAPConnectionOptions();
        options.setConnectTimeoutMillis(5000);
        options.setResponseTimeoutMillis(30000);
        try {
            LDAPConnection conn = ssl
                    ? new LDAPConnection(new SSLUtil(new TrustStoreTrustManager(System.getProperty(
                    "javax.net.ssl.trustStore", System.getProperty("java.home") + "/lib/security/cacerts")))
                    .createSSLSocketFactory(), options, uri.getHost(), port)
                    : new LDAPConnection(options, uri.getHost(), port);
            if (cred.get("bindDn") != null) {
                conn.bind(cred.get("bindDn"), cred.get("password"));
            }
            return new LDAPConnectionPool(conn, 1);
        } catch (LDAPException | GeneralSecurityException e) {
            throw new ConnectorException("LDAP connection failed: " + e.getMessage(), true, e);
        }
    }

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }
}
