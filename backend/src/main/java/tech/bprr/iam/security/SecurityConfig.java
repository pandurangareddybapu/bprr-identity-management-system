package tech.bprr.iam.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;
import tech.bprr.iam.shared.tenant.TenantContext;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, TenantAwareJwtResolver resolver, SecurityProperties props,
                            RateLimitFilter rateLimit) throws Exception {
        http.securityMatcher("/**")
                .csrf(c -> c.disable()) // bearer tokens only; no cookies or browser sessions
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(c -> c.configurationSource(cors(props)))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000)))
                .authorizeHttpRequests(a -> {
                    a.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    a.requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info").permitAll();
                    a.requestMatchers("/api/v1/public/**").permitAll();
                    if (props.apiDocsEnabled()) {
                        a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    a.requestMatchers("/error").permitAll();
                    a.requestMatchers("/api/**", "/scim/**").authenticated();
                    a.anyRequest().denyAll();
                })
                .oauth2ResourceServer(o -> o.authenticationManagerResolver(resolver))
                .addFilterBefore(new TenantContextCleanupFilter(), BearerTokenAuthenticationFilter.class)
                .addFilterBefore(rateLimit, BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new TenantBindingFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    private static CorsConfigurationSource cors(SecurityProperties props) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(props.allowedOrigins() == null ? List.of() : props.allowedOrigins());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Correlation-Id", "If-Match"));
        c.setExposedHeaders(List.of("X-Correlation-Id", "Content-Disposition"));
        c.setAllowCredentials(false);
        c.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", c);
        return source;
    }

    /** Binds the authenticated actor's tenant for the rest of the request (platform operators get none). */
    static final class TenantBindingFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            tech.bprr.iam.shared.security.Actors.current().ifPresent(actor -> {
                if (actor.tenantId() != null) {
                    TenantContext.set(actor.tenantId());
                } else {
                    TenantContext.clear();
                }
            });
            chain.doFilter(request, response);
        }
    }

    /** Guarantees no tenant binding leaks between requests on pooled threads. */
    static final class TenantContextCleanupFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            TenantContext.clear();
            try {
                chain.doFilter(request, response);
            } finally {
                TenantContext.clear();
            }
        }
    }
}
