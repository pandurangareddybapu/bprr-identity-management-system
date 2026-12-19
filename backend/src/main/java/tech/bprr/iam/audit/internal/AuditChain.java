package tech.bprr.iam.audit.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import tech.bprr.iam.shared.json.Json;

/** Canonical hashing for the per-tenant audit chain. */
final class AuditChain {

    static final String GENESIS = "0".repeat(64);

    private AuditChain() {
    }

    static String hash(String prevHash, long sequence, UUID tenantId, Instant occurredAt, UUID actorId,
                       UUID subjectId, String action, String resourceType, String resourceId, String outcome,
                       String correlationId, Map<String, Object> details) {
        String canonical = String.join("|", prevHash, Long.toString(sequence), tenantId.toString(),
                Long.toString(occurredAt.getEpochSecond()) + "." + (occurredAt.getNano() / 1000),
                actorId.toString(), subjectId == null ? "" : subjectId.toString(), action, resourceType,
                resourceId == null ? "" : resourceId, outcome, correlationId, canonicalJson(details));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    static String canonicalJson(Map<String, Object> details) {
        return Json.write(sort(details));
    }

    @SuppressWarnings("unchecked")
    private static Object sort(Object v) {
        if (v instanceof Map<?, ?> m) {
            TreeMap<String, Object> t = new TreeMap<>();
            m.forEach((k, val) -> t.put(String.valueOf(k), sort(val)));
            return t;
        }
        if (v instanceof java.util.List<?> l) {
            return l.stream().map(AuditChain::sort).toList();
        }
        return v;
    }
}
