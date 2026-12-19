package tech.bprr.iam.integration.secrets;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tech.bprr.iam.shared.error.ApiException;

/** OpenBao Transit secrets engine: keys never leave OpenBao; derived keys bind ciphertext to a context. */
@Component
@ConditionalOnProperty(name = "iam.secrets.provider", havingValue = "openbao")
@CircuitBreaker(name = "openbao")
public class OpenBaoTransitCipher implements SecretCipher {

    private final RestClient http;
    private final SecretsProperties props;

    public OpenBaoTransitCipher(SecretsProperties props, RestClient.Builder builder) {
        if (props.openbaoUrl() == null || props.openbaoToken() == null || props.transitKey() == null) {
            throw new IllegalStateException("iam.secrets.openbao-url, openbao-token and transit-key are required");
        }
        this.props = props;
        this.http = builder.clone().baseUrl(props.openbaoUrl())
                .defaultHeader("X-Vault-Token", props.openbaoToken()).build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public String encrypt(String plaintext, String context) {
        try {
            Map<String, Object> body = http.post().uri("/v1/{mount}/encrypt/{key}", mount(), props.transitKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("plaintext", b64(plaintext), "context", b64(context))).retrieve().body(Map.class);
            return (String) ((Map<String, Object>) body.get("data")).get("ciphertext");
        } catch (RestClientException | NullPointerException e) {
            throw ApiException.upstream("openbao", "Encryption service unavailable");
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public String decrypt(String ciphertext, String context) {
        try {
            Map<String, Object> body = http.post().uri("/v1/{mount}/decrypt/{key}", mount(), props.transitKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("ciphertext", ciphertext, "context", b64(context))).retrieve().body(Map.class);
            String p = (String) ((Map<String, Object>) body.get("data")).get("plaintext");
            return new String(Base64.getDecoder().decode(p), StandardCharsets.UTF_8);
        } catch (RestClientException | NullPointerException e) {
            throw ApiException.upstream("openbao", "Encryption service unavailable");
        }
    }

    @Override
    public boolean healthy() {
        try {
            http.get().uri("/v1/sys/health").retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            return false;
        }
    }

    private String mount() {
        return props.transitMount() == null ? "transit" : props.transitMount();
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
