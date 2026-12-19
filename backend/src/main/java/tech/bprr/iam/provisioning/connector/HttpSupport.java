package tech.bprr.iam.provisioning.connector;

import java.time.Duration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Shared HTTP client construction and error classification for REST connectors. */
public final class HttpSupport {

    private HttpSupport() {
    }

    public static RestClient client(RestClient.Builder builder, String baseUrl, String authorizationHeader) {
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(Duration.ofSeconds(5));
        rf.setReadTimeout(Duration.ofSeconds(30));
        RestClient.Builder b = builder.clone().baseUrl(baseUrl).requestFactory(rf);
        if (authorizationHeader != null) {
            b.defaultHeader("Authorization", authorizationHeader);
        }
        return b.build();
    }

    public static ConnectorException classify(String system, RestClientException e) {
        if (e instanceof HttpStatusCodeException h) {
            HttpStatusCode s = h.getStatusCode();
            boolean retryable = s.is5xxServerError() || s.value() == 429 || s.value() == 408;
            String body = h.getResponseBodyAsString();
            String detail = body == null ? "" : body.substring(0, Math.min(body.length(), 300));
            return new ConnectorException(system + " returned " + s.value() + ": " + detail, retryable, e);
        }
        return new ConnectorException(system + " unreachable: " + e.getMessage(), true, e);
    }
}
