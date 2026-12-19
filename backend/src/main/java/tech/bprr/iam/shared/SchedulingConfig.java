package tech.bprr.iam.shared;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Background jobs (lifecycle, provisioning, notifications, SLA, governance). Jobs are multi-instance safe
 * (SKIP LOCKED claims, idempotent processing); disable with {@code iam.scheduling.enabled=false}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "iam.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
