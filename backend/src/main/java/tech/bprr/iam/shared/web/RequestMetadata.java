package tech.bprr.iam.shared.web;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;

/** Request-scoped metadata (correlation id, client ip, user agent) available to audit and risk components. */
public final class RequestMetadata {

    private static final ThreadLocal<Data> CURRENT = new ThreadLocal<>();

    private RequestMetadata() {
    }

    public record Data(String correlationId, String clientIp, String userAgent) {
    }

    static void bind(String correlationId, String ip, String userAgent) {
        String ua = userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 512));
        CURRENT.set(new Data(correlationId, ip, ua));
    }

    static void clear() {
        CURRENT.remove();
    }

    public static Optional<Data> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static String correlationId() {
        Data d = CURRENT.get();
        if (d != null) {
            return d.correlationId();
        }
        String mdc = MDC.get(CorrelationIdFilter.MDC_KEY);
        return mdc != null ? mdc : "sys-" + UUID.randomUUID();
    }
}
