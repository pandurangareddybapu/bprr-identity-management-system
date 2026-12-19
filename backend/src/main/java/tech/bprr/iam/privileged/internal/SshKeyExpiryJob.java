package tech.bprr.iam.privileged.internal;

import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Component
class SshKeyExpiryJob {

    private final PrivilegedAccessService service;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;

    SshKeyExpiryJob(PrivilegedAccessService service, TenantRegistry tenants, TransactionTemplate tx) {
        this.service = service;
        this.tenants = tenants;
        this.tx = tx;
    }

    @Scheduled(cron = "${iam.jobs.ssh-key-expiry-cron:0 10 * * * *}")
    void run() {
        for (UUID t : tenants.activeTenantIds()) {
            TenantContext.runAs(t, () -> tx.executeWithoutResult(s -> service.expireKeys()));
        }
    }
}
