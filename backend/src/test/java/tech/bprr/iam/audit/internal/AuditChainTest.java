package tech.bprr.iam.audit.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditChainTest {

    private final UUID tenant = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final Instant at = Instant.parse("2026-12-19T10:15:30.123456Z");

    @Test
    void hashIsDeterministicAndKeyOrderIndependent() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("b", 2);
        a.put("a", Map.of("y", 1, "x", 2));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("a", Map.of("x", 2, "y", 1));
        b.put("b", 2);
        assertThat(hash("prev", a)).isEqualTo(hash("prev", b)).hasSize(64);
    }

    @Test
    void anyChangeChangesHash() {
        Map<String, Object> d = Map.of("k", "v");
        String h = hash(AuditChain.GENESIS, d);
        assertThat(hash("x".repeat(64), d)).isNotEqualTo(h);
        assertThat(hash(AuditChain.GENESIS, Map.of("k", "w"))).isNotEqualTo(h);
        assertThat(AuditChain.hash(new AuditChain.Fields(AuditChain.GENESIS, 7, tenant, at, actor, "IDENTITY", null,
                "identity.created", "identity", "r1", "SUCCESS", "changed", "corr-1234", "api", "10.0.0.1", "ua", d)))
                .isNotEqualTo(h);
    }

    @Test
    void redactorMasksSecretsRecursively() {
        Map<String, Object> r = Redactor.redact(Map.of("password", "p", "nested", Map.of("clientSecret", "s",
                "name", "ok"), "otpCode", "123", "accessToken", "t"));
        assertThat(r.get("password")).isEqualTo(Redactor.MASK);
        assertThat(r.get("otpCode")).isEqualTo(Redactor.MASK);
        assertThat(r.get("accessToken")).isEqualTo(Redactor.MASK);
        assertThat(((Map<?, ?>) r.get("nested")).get("clientSecret")).isEqualTo(Redactor.MASK);
        assertThat(((Map<?, ?>) r.get("nested")).get("name")).isEqualTo("ok");
    }

    private String hash(String prev, Map<String, Object> details) {
        return AuditChain.hash(new AuditChain.Fields(prev, 7, tenant, at, actor, "IDENTITY", null, "identity.created",
                "identity", "r1", "SUCCESS", null, "corr-1234", "api", "10.0.0.1", "ua", details));
    }
}
