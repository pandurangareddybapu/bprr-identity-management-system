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

    /** Covers every stored column so no field can be altered without breaking the chain. */
    record Fields(String prevHash, long sequence, UUID tenantId, Instant occurredAt, UUID actorId, String actorType,
                  UUID subjectId, String action, String resourceType, String resourceId, String outcome, String reason,
                  String correlationId, String source, String clientIp, String userAgent, Map<String, Object> details) {
    }

    static String hash(Fields f) {
        String canonical = String.join("\u001f", f.prevHash(), Long.toString(f.sequence()), f.tenantId().toString(),
                f.occurredAt().getEpochSecond() + "." + (f.occurredAt().getNano() / 1000), f.actorId().toString(),
                n(f.actorType()), f.subjectId() == null ? "" : f.subjectId().toString(), f.action(), f.resourceType(),
                n(f.resourceId()), f.outcome(), n(f.reason()), f.correlationId(), n(f.source()), n(f.clientIp()),
                n(f.userAgent()), canonicalJson(f.details()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String n(String s) {
        return s == null ? "\u0000" : s;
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
