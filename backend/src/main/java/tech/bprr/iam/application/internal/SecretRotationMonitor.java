package tech.bprr.iam.application.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.application.ApplicationEvents.ClientSecretRotationDue;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/** Daily check for client secrets exceeding the rotation policy; owners are notified via events. */
@Component
class SecretRotationMonitor {

    private final ApplicationService service;
    private final ApplicationRepository apps;
    private final TenantRegistry tenants;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final int maxAgeDays;

    SecretRotationMonitor(ApplicationService service, ApplicationRepository apps, TenantRegistry tenants,
                          ApplicationEventPublisher events, TransactionTemplate tx,
                          @Value("${iam.applications.max-secret-age-days:90}") int maxAgeDays) {
        this.service = service;
        this.apps = apps;
        this.tenants = tenants;
        this.events = events;
        this.tx = tx;
        this.maxAgeDays = maxAgeDays;
    }

    @Scheduled(cron = "${iam.jobs.secret-rotation-cron:0 15 6 * * *}")
    void check() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(s -> {
                for (ApplicationClient c : service.clientsWithSecretsOlderThan(maxAgeDays)) {
                    apps.findById(c.getApplicationId())
                            .filter(a -> a.getStatus() != Application.Status.DECOMMISSIONED)
                            .ifPresent(a -> events.publishEvent(new ClientSecretRotationDue(tenantId, a.getId(),
                                    a.getOwnerIdentityId(), c.getExternalClientId(),
                                    Duration.between(c.getSecretRotatedAt(), Instant.now()).toDays())));
                }
            }));
        }
    }
}
