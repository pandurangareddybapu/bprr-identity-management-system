package tech.bprr.iam.audit.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Removes sensitive values from audit details regardless of what callers pass. */
final class Redactor {

    private static final Pattern SENSITIVE = Pattern.compile(
            "pass(word|wd|phrase)?|secret|token|otp|totp|credential|private.?key|authorization|cookie|api.?key|pin",
            Pattern.CASE_INSENSITIVE);
    static final String MASK = "[REDACTED]";

    private Redactor() {
    }

    static Map<String, Object> redact(Map<String, Object> details) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (details == null) {
            return out;
        }
        details.forEach((k, v) -> out.put(k, SENSITIVE.matcher(k.toLowerCase(Locale.ROOT)).find() ? MASK : value(v)));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object value(Object v) {
        if (v instanceof Map<?, ?> m) {
            return redact((Map<String, Object>) m);
        }
        if (v instanceof List<?> l) {
            return l.stream().map(Redactor::value).toList();
        }
        if (v instanceof String s && s.length() > 2000) {
            return s.substring(0, 2000) + "...";
        }
        return v;
    }
}
