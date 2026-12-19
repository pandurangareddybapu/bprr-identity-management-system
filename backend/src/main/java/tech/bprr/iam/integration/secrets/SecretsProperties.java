package tech.bprr.iam.integration.secrets;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param provider     {@code openbao} (production) or {@code local} (development/test only)
 * @param openbaoUrl   OpenBao address
 * @param openbaoToken token with transit encrypt/decrypt on {@code transitKey}; normally injected by the
 *                     OpenBao agent or Kubernetes auth, never committed
 * @param localKey     base64 256-bit key for the local provider, supplied via environment
 */
@ConfigurationProperties("iam.secrets")
public record SecretsProperties(String provider, String openbaoUrl, String openbaoToken, String transitMount,
                                String transitKey, String localKey) {
}
