package tech.bprr.iam.workflow.internal;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Component
class WorkflowScheduler {

    private static final Logger log = LoggerFactory.getLogger(WorkflowScheduler.class);

    private final WorkflowService workflow;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;

    WorkflowScheduler(WorkflowService workflow, TenantRegistry tenants, TransactionTemplate tx) {
        this.workflow = workflow;
        this.tenants = tenants;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${iam.jobs.workflow-sla-interval:PT5M}")
    void run() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            try {
                TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(s -> workflow.processSla()));
            } catch (RuntimeException e) {
                log.error("Workflow SLA processing failed for tenant {}", tenantId, e);
            }
        }
    }
}
