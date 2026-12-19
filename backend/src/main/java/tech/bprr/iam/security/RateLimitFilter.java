package tech.bprr.iam.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fixed-window rate limiting in Valkey for unauthenticated discovery and SCIM endpoints, shared by all
 * instances. Fails open if Valkey is unavailable (availability over throttling; the gateway enforces a
 * coarse global limit as the second layer).
 */
@Component
class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final StringRedisTemplate redis;
    private final int perMinute;

    RateLimitFilter(StringRedisTemplate redis, SecurityProperties props) {
        this.redis = redis;
        this.perMinute = props.publicRateLimit() <= 0 ? 120 : props.publicRateLimit();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !(uri.startsWith("/api/v1/public/") || uri.startsWith("/scim/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long window = Instant.now().getEpochSecond() / 60;
        String key = "rl:" + (request.getRequestURI().startsWith("/scim/") ? "scim" : "pub") + ":"
                + request.getRemoteAddr() + ":" + window;
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofSeconds(90));
            }
            if (count != null && count > perMinute) {
                response.setStatus(429);
                response.setHeader("Retry-After", String.valueOf(60 - Instant.now().getEpochSecond() % 60));
                response.setContentType("application/problem+json");
                response.getWriter().write("{\"type\":\"https://www.bprr.tech/problems/rate_limited\","
                        + "\"title\":\"Too Many Requests\",\"status\":429,\"code\":\"rate_limited\"}");
                return;
            }
        } catch (RuntimeException e) {
            log.debug("Rate limiter unavailable, allowing request: {}", e.getMessage());
        }
        chain.doFilter(request, response);
    }
}
