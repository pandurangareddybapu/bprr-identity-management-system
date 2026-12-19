package tech.bprr.iam.integration.opa;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Open Policy Agent REST adapter ({@code POST /v1/data/<path>}). Fails closed: any error, timeout or open circuit
 * yields a deny decision.
 */
@Component
public class OpaPolicyEngine implements PolicyEngine {

    private static final Logger log = LoggerFactory.getLogger(OpaPolicyEngine.class);

    private final RestClient http;
    private final OpaProperties props;
    private final OpaPolicyEngine self;

    public OpaPolicyEngine(OpaProperties props, RestClient.Builder builder,
                           @org.springframework.context.annotation.Lazy OpaPolicyEngine self) {
        this.props = props;
        this.self = self;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        Duration timeout = props.timeout() == null ? Duration.ofMillis(800) : props.timeout();
        rf.setConnectTimeout(timeout);
        rf.setReadTimeout(timeout);
        this.http = builder.clone().baseUrl(props.url()).requestFactory(rf).build();
    }

    @Override
    public PolicyDecision evaluate(Map<String, Object> input) {
        return evaluate(props.decisionPath(), input);
    }

    @Override
    public PolicyDecision evaluate(String decisionPath, Map<String, Object> input) {
        try {
            return self.query(decisionPath, input);
        } catch (CallNotPermittedException e) {
            return PolicyDecision.deny("policy_engine_unavailable");
        } catch (RuntimeException e) {
            log.warn("OPA evaluation failed, denying: {}", e.getMessage());
            return PolicyDecision.deny("policy_engine_error");
        }
    }

    @CircuitBreaker(name = "opa")
    @SuppressWarnings("unchecked")
    public PolicyDecision query(String decisionPath, Map<String, Object> input) {
        Map<String, Object> response = http.post().uri("/v1/data/" + decisionPath.replace('.', '/'))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("input", input)).retrieve().body(Map.class);
        Object result = response == null ? null : response.get("result");
        if (!(result instanceof Map<?, ?> r)) {
            return PolicyDecision.deny("policy_undefined");
        }
        boolean allow = Boolean.TRUE.equals(r.get("allow"));
        List<String> reasons = r.get("reasons") instanceof List<?> l ? l.stream().map(String::valueOf).toList()
                : List.of();
        List<String> obligations = r.get("obligations") instanceof List<?> l
                ? l.stream().map(String::valueOf).toList() : List.of();
        return new PolicyDecision(allow, reasons, obligations);
    }

    @Override
    public boolean healthy() {
        try {
            http.get().uri("/health").retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            return false;
        }
    }
}
