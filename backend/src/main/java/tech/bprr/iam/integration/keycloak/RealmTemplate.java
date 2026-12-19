package tech.bprr.iam.integration.keycloak;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Secure-by-default realm definition for a tenant (realm-per-tenant strategy, see ADR-0002). Credentials, MFA,
 * brute-force protection and sessions are enforced by Keycloak; BPRR only declares the desired configuration.
 */
public final class RealmTemplate {

    public static final List<String> AUDITED_EVENT_TYPES = List.of("LOGIN", "LOGIN_ERROR", "LOGOUT",
            "LOGOUT_ERROR", "CODE_TO_TOKEN", "CODE_TO_TOKEN_ERROR", "REFRESH_TOKEN_ERROR",
            "CLIENT_LOGIN", "CLIENT_LOGIN_ERROR", "UPDATE_PASSWORD", "UPDATE_TOTP", "REMOVE_TOTP",
            "UPDATE_CREDENTIAL", "REMOVE_CREDENTIAL", "VERIFY_EMAIL", "RESET_PASSWORD", "RESET_PASSWORD_ERROR",
            "IDENTITY_PROVIDER_LOGIN", "IDENTITY_PROVIDER_LOGIN_ERROR", "USER_DISABLED_BY_TEMPORARY_LOCKOUT",
            "USER_DISABLED_BY_PERMANENT_LOCKOUT");

    private RealmTemplate() {
    }

    public static Map<String, Object> tenantRealm(String realm, String displayName, UUID tenantId,
                                                  KeycloakProperties props, boolean selfRegistration,
                                                  List<String> portalRedirects, List<String> webOrigins,
                                                  Map<String, String> smtpServer) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("realm", realm);
        r.put("displayName", displayName);
        r.put("enabled", true);
        r.put("sslRequired", "external");
        r.put("registrationAllowed", selfRegistration);
        r.put("registrationEmailAsUsername", selfRegistration);
        r.put("loginWithEmailAllowed", true);
        r.put("duplicateEmailsAllowed", false);
        r.put("resetPasswordAllowed", true);
        r.put("verifyEmail", true);
        r.put("rememberMe", false);
        r.put("editUsernameAllowed", false);
        // Brute force detection
        r.put("bruteForceProtected", true);
        r.put("permanentLockout", false);
        r.put("failureFactor", 5);
        r.put("waitIncrementSeconds", 60);
        r.put("maxFailureWaitSeconds", 900);
        r.put("minimumQuickLoginWaitSeconds", 60);
        r.put("quickLoginCheckMilliSeconds", 1000);
        r.put("maxDeltaTimeSeconds", 43200);
        // Credential policy (hashing algorithm left at the Keycloak release default)
        r.put("passwordPolicy", "length(12) and maxLength(128) and upperCase(1) and lowerCase(1) and digits(1)"
                + " and specialChars(1) and notUsername and notEmail and passwordHistory(5)");
        r.put("otpPolicyType", "totp");
        r.put("otpPolicyAlgorithm", "HmacSHA1");
        r.put("otpPolicyDigits", 6);
        r.put("otpPolicyPeriod", 30);
        r.put("otpPolicyLookAheadWindow", 1);
        r.put("webAuthnPolicyRpEntityName", displayName);
        r.put("webAuthnPolicyUserVerificationRequirement", "preferred");
        r.put("webAuthnPolicyPasswordlessRpEntityName", displayName);
        r.put("webAuthnPolicyPasswordlessUserVerificationRequirement", "required");
        // Tokens and sessions
        r.put("accessTokenLifespan", 300);
        r.put("accessTokenLifespanForImplicitFlow", 0);
        r.put("ssoSessionIdleTimeout", 1800);
        r.put("ssoSessionMaxLifespan", 36000);
        r.put("offlineSessionIdleTimeout", 2592000);
        r.put("revokeRefreshToken", true);
        r.put("refreshTokenMaxReuse", 0);
        r.put("actionTokenGeneratedByUserLifespan", 900);
        r.put("actionTokenGeneratedByAdminLifespan", 86400);
        // Events feed BPRR risk, session and reporting modules
        r.put("eventsEnabled", true);
        r.put("eventsExpiration", 2592000);
        r.put("enabledEventTypes", AUDITED_EVENT_TYPES);
        r.put("adminEventsEnabled", true);
        r.put("adminEventsDetailsEnabled", false);
        r.put("internationalizationEnabled", true);
        r.put("supportedLocales", List.of("en"));
        r.put("defaultLocale", "en");
        r.put("attributes", Map.of("bprrTenantId", tenantId.toString()));
        if (smtpServer != null && !smtpServer.isEmpty()) {
            r.put("smtpServer", smtpServer);
        }
        r.put("clients", List.of(portalClient(props, tenantId, portalRedirects, webOrigins),
                mobileClient(props, tenantId)));
        return r;
    }

    static Map<String, Object> portalClient(KeycloakProperties props, UUID tenantId, List<String> redirects,
                                            List<String> origins) {
        Map<String, Object> c = baseOidcPublicClient(props.portalClientId(), "BPRR Identity Portal", props, tenantId);
        c.put("redirectUris", redirects);
        c.put("webOrigins", origins);
        c.put("attributes", Map.of("pkce.code.challenge.method", "S256",
                "post.logout.redirect.uris", String.join("##", origins.stream().map(o -> o + "/").toList()),
                "oauth2.device.authorization.grant.enabled", "false"));
        return c;
    }

    static Map<String, Object> mobileClient(KeycloakProperties props, UUID tenantId) {
        Map<String, Object> c = baseOidcPublicClient("bprr-mobile", "BPRR Mobile", props, tenantId);
        c.put("redirectUris", List.of("tech.bprr.iam:/oauthredirect"));
        c.put("webOrigins", List.of());
        c.put("attributes", Map.of("pkce.code.challenge.method", "S256",
                "post.logout.redirect.uris", "tech.bprr.iam:/logout"));
        return c;
    }

    private static Map<String, Object> baseOidcPublicClient(String clientId, String name, KeycloakProperties props,
                                                            UUID tenantId) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("clientId", clientId);
        c.put("name", name);
        c.put("enabled", true);
        c.put("protocol", "openid-connect");
        c.put("publicClient", true);
        c.put("standardFlowEnabled", true);
        c.put("implicitFlowEnabled", false);
        c.put("directAccessGrantsEnabled", false);
        c.put("serviceAccountsEnabled", false);
        c.put("frontchannelLogout", true);
        c.put("fullScopeAllowed", false);
        c.put("protocolMappers", new ArrayList<>(List.of(audienceMapper(props.apiAudience()),
                tenantClaimMapper(tenantId))));
        return c;
    }

    public static Map<String, Object> audienceMapper(String audience) {
        return Map.of("name", "bprr-api-audience", "protocol", "openid-connect", "protocolMapper",
                "oidc-audience-mapper", "config", Map.of("included.custom.audience", audience,
                        "access.token.claim", "true", "id.token.claim", "false", "introspection.token.claim", "true"));
    }

    public static Map<String, Object> tenantClaimMapper(UUID tenantId) {
        return Map.of("name", "bprr-tenant-id", "protocol", "openid-connect", "protocolMapper",
                "oidc-hardcoded-claim-mapper", "config", Map.of("claim.name", "tenant_id",
                        "claim.value", tenantId.toString(), "jsonType.label", "String",
                        "access.token.claim", "true", "id.token.claim", "true", "userinfo.token.claim", "true",
                        "introspection.token.claim", "true"));
    }
}
