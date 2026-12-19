package tech.bprr.iam.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param allowedOrigins     exact browser origins allowed by CORS (portal origins)
 * @param apiDocsEnabled     expose OpenAPI/Swagger UI without authentication (disable in production)
 * @param publicRateLimit    requests per minute per client IP on public/SCIM endpoints
 * @param platformOperatorRole realm role in the platform realm that grants platform operation
 */
@ConfigurationProperties("iam.security")
public record SecurityProperties(List<String> allowedOrigins, boolean apiDocsEnabled, int publicRateLimit,
                                 String platformOperatorRole) {
}
