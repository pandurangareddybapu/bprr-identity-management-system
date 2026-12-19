package tech.bprr.iam.governance.internal;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Component
class GovernanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(GovernanceScheduler.class);

    private final GovernanceService governance;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;

    GovernanceScheduler(GovernanceService governance, TenantRegistry tenants, TransactionTemplate tx) {
        this.governance = governance;
        this.tenants = tenants;
        this.tx = tx;
    }

    @Scheduled(cron = "${iam.jobs.governance-cron:0 0 3 * * *}")
    void daily() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            try {
                TenantContext.runAs(tenantId, () -> {
                    tx.executeWithoutResult(s -> governance.completeOverdue());
                    Integer opened = tx.execute(s -> governance.scanFindings());
                    log.info("Governance scan for tenant {} opened {} findings", tenantId, opened);
                });
            } catch (RuntimeException e) {
                log.error("Governance processing failed for tenant {}", tenantId, e);
            }
        }
    }
}
