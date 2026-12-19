package tech.bprr.iam.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A security-relevant action. {@code details} may contain before/after values; sensitive keys are redacted
 * before persistence. Never put passwords, tokens, MFA secrets or private keys here.
 */
public record AuditEntry(String action, String resourceType, String resourceId, UUID subjectId, Outcome outcome,
                         String reason, Map<String, Object> details) {

    public enum Outcome { SUCCESS, FAILURE, DENIED }

    public static Builder of(String action, String resourceType, Object resourceId) {
        return new Builder(action, resourceType, resourceId == null ? null : resourceId.toString());
    }

    public static final class Builder {
        private final String action;
        private final String resourceType;
        private final String resourceId;
        private UUID subjectId;
        private Outcome outcome = Outcome.SUCCESS;
        private String reason;
        private final Map<String, Object> details = new LinkedHashMap<>();

        private Builder(String action, String resourceType, String resourceId) {
            this.action = action;
            this.resourceType = resourceType;
            this.resourceId = resourceId;
        }

        public Builder subject(UUID subjectId) {
            this.subjectId = subjectId;
            return this;
        }

        public Builder outcome(Outcome outcome) {
            this.outcome = outcome;
            return this;
        }

        public Builder reason(String reason) {
            this.reason = reason;
            return this;
        }

        public Builder detail(String key, Object value) {
            if (value != null) {
                details.put(key, value instanceof Enum<?> e ? e.name() : value);
            }
            return this;
        }

        public Builder change(String field, Object before, Object after) {
            if (before == null ? after != null : !before.equals(after)) {
                Map<String, Object> diff = new LinkedHashMap<>();
                diff.put("before", before instanceof Enum<?> e ? e.name() : before);
                diff.put("after", after instanceof Enum<?> e ? e.name() : after);
                details.put(field, diff);
            }
            return this;
        }

        public AuditEntry build() {
            return new AuditEntry(action, resourceType, resourceId, subjectId, outcome, reason, Map.copyOf(details));
        }
    }
}
