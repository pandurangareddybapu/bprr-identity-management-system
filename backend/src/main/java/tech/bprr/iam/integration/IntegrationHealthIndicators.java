package tech.bprr.iam.integration;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.opa.PolicyEngine;
import tech.bprr.iam.integration.secrets.SecretCipher;

/** Health of the independently deployed identity infrastructure (exposed under actuator health groups). */
@Configuration(proxyBeanMethods = false)
class IntegrationHealthIndicators {

    @Bean
    HealthIndicator keycloakHealthIndicator(KeycloakAdminClient keycloak) {
        return () -> keycloak.ping() ? Health.up().build() : Health.down().withDetail("reason", "token").build();
    }

    @Bean
    HealthIndicator opaHealthIndicator(PolicyEngine opa) {
        return () -> opa.healthy() ? Health.up().build() : Health.down().build();
    }

    @Bean
    HealthIndicator secretsHealthIndicator(SecretCipher cipher) {
        return () -> cipher.healthy() ? Health.up().build() : Health.down().build();
    }
}
