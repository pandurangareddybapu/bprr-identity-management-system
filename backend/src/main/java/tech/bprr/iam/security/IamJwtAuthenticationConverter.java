package tech.bprr.iam.security;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.EffectiveAccess;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/**
 * Maps a validated token to a BPRR actor. Authorities are BPRR permissions computed server-side from role
 * assignments, never taken from token claims (except the platform operator realm role).
 */
@Component
class IamJwtAuthenticationConverter {

    private final KeycloakProperties kc;
    private final SecurityProperties security;
    private final TenantRegistry tenants;
    private final IdentityDirectory identities;
    private final AuthorizationService authorization;

    IamJwtAuthenticationConverter(KeycloakProperties kc, SecurityProperties security, TenantRegistry tenants,
                                  IdentityDirectory identities, AuthorizationService authorization) {
        this.kc = kc;
        this.security = security;
        this.tenants = tenants;
        this.identities = identities;
        this.authorization = authorization;
    }

    IamAuthentication convert(Jwt jwt, String realm) {
        Set<String> amr = new HashSet<>(jwt.getClaimAsStringList("amr") == null ? List.of()
                : jwt.getClaimAsStringList("amr"));
        String acr = jwt.getClaimAsString("acr");
        String clientId = jwt.getClaimAsString("azp");
        if (realm.equals(kc.platformRealm())) {
            Object realmAccess = jwt.getClaim("realm_access");
            boolean operator = realmAccess instanceof Map<?, ?> m && m.get("roles") instanceof List<?> roles
                    && roles.contains(security.platformOperatorRole());
            if (!operator) {
                throw new DisabledException("Not a platform operator");
            }
            CurrentActor actor = new CurrentActor(null, null, jwt.getSubject(),
                    jwt.getClaimAsString("preferred_username"), Set.of(Permissions.PLATFORM_OPERATOR), Map.of(), true,
                    amr, acr, clientId);
            return new IamAuthentication(actor, jwt, List.of(new SimpleGrantedAuthority(Permissions.PLATFORM_OPERATOR)));
        }
        TenantRegistry.TenantInfo tenant = tenants.findByRealm(realm).filter(TenantRegistry.TenantInfo::active)
                .orElseThrow(() -> new DisabledException("Tenant inactive"));
        TenantContext.set(tenant.id());
        IdentitySummary identity = identities.findBySubject(jwt.getSubject()).orElseGet(() ->
                identities.linkOrCreateFromToken(jwt.getSubject(), jwt.getClaimAsString("preferred_username"),
                        Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")) ? jwt.getClaimAsString("email")
                                : null, jwt.getClaimAsString("given_name"), jwt.getClaimAsString("family_name"),
                        IdentityType.valueOf(tenant.defaultIdentityType())));
        if (identity.status() != LifecycleStatus.ACTIVE && identity.status() != LifecycleStatus.INVITED) {
            throw new DisabledException("Identity is " + identity.status());
        }
        EffectiveAccess access = authorization.effectiveAccess(identity.id());
        Set<String> perms = new HashSet<>(access.permissions());
        CurrentActor actor = new CurrentActor(tenant.id(), identity.id(), jwt.getSubject(), identity.username(),
                Set.copyOf(perms), access.scopedPermissions(), false, amr, acr, clientId);
        return new IamAuthentication(actor, jwt, perms.stream().map(SimpleGrantedAuthority::new).toList());
    }
}
