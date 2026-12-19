package tech.bprr.iam.integration.keycloak;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param serverUrl   internal base URL used by the platform for admin API calls
 * @param publicUrl   browser-facing base URL; token issuers are {@code publicUrl/realms/{realm}}
 * @param adminRealm  realm holding the admin service client (normally {@code master})
 * @param platformRealm realm for BPRR platform operators
 * @param apiAudience audience every BPRR API access token must carry
 */
@Validated
@ConfigurationProperties("iam.keycloak")
public record KeycloakProperties(@NotBlank String serverUrl, @NotBlank String publicUrl, @NotBlank String adminRealm,
                                 @NotBlank String adminClientId, @NotBlank String adminClientSecret,
                                 @NotBlank String platformRealm, @NotBlank String apiAudience,
                                 @NotBlank String portalClientId, String portalBaseUrl,
                                 Duration connectTimeout, Duration readTimeout) {

    public String issuerFor(String realm) {
        return stripSlash(publicUrl) + "/realms/" + realm;
    }

    static String stripSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
