package tech.bprr.iam.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.stereotype.Component;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/**
 * Accepts tokens only from trusted issuers: the platform realm and realms of ACTIVE tenants. Keys are fetched
 * from the internal Keycloak URL; the issuer claim must equal the public issuer URL; the API audience is
 * mandatory; only RS256/ES256/PS256 signatures are accepted by Nimbus defaults for the JWK set.
 */
@Component
class TenantAwareJwtResolver implements AuthenticationManagerResolver<HttpServletRequest> {

    private final KeycloakProperties kc;
    private final TenantRegistry tenants;
    private final IamJwtAuthenticationConverter converter;
    private final Cache<String, AuthenticationManager> managers = Caffeine.newBuilder().maximumSize(10_000)
            .expireAfterAccess(Duration.ofHours(1)).build();
    private final JwtIssuerAuthenticationManagerResolver delegate;

    TenantAwareJwtResolver(KeycloakProperties kc, TenantRegistry tenants, IamJwtAuthenticationConverter converter) {
        this.kc = kc;
        this.tenants = tenants;
        this.converter = converter;
        this.delegate = new JwtIssuerAuthenticationManagerResolver(issuer -> realmOf(issuer)
                .map(realm -> managers.get(issuer, k -> build(realm, issuer))).orElse(null));
    }

    @Override
    public AuthenticationManager resolve(HttpServletRequest request) {
        return delegate.resolve(request);
    }

    Optional<String> realmOf(String issuer) {
        String prefix = kc.issuerFor("");
        if (issuer == null || !issuer.startsWith(prefix)) {
            return Optional.empty();
        }
        String realm = issuer.substring(prefix.length());
        if (realm.equals(kc.platformRealm())) {
            return Optional.of(realm);
        }
        return tenants.findByRealm(realm).filter(TenantRegistry.TenantInfo::active).map(TenantRegistry.TenantInfo::realm);
    }

    private AuthenticationManager build(String realm, String issuer) {
        String jwks = (kc.serverUrl().endsWith("/") ? kc.serverUrl().substring(0, kc.serverUrl().length() - 1)
                : kc.serverUrl()) + "/realms/" + realm + "/protocol/openid-connect/certs";
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience() != null
                && jwt.getAudience().contains(kc.apiAudience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Missing API audience", null));
        OAuth2TokenValidator<Jwt> tenantActive = jwt -> realm.equals(kc.platformRealm())
                || tenants.findByRealm(realm).filter(TenantRegistry.TenantInfo::active).isPresent()
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Tenant is not active", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                JwtValidators.createDefaultWithIssuer(issuer), audience, tenantActive)));
        JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
        provider.setJwtAuthenticationConverter(jwt -> converter.convert(jwt, realm));
        return authentication -> {
            try {
                return provider.authenticate(authentication);
            } catch (InvalidBearerTokenException e) {
                throw e;
            }
        };
    }
}
