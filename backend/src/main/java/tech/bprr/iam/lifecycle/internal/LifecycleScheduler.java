package tech.bprr.iam.lifecycle.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.lifecycle.LifecycleEvents.EngagementEndingSoon;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/** Daily processing of start dates, end dates and upcoming contract expiries. */
@Component
class LifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(LifecycleScheduler.class);

    private final EmploymentRepository employments;
    private final WorkforceService workforce;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;

    LifecycleScheduler(EmploymentRepository employments, WorkforceService workforce, TenantRegistry tenants,
                       TransactionTemplate tx, ApplicationEventPublisher events) {
        this.employments = employments;
        this.workforce = workforce;
        this.tenants = tenants;
        this.tx = tx;
        this.events = events;
    }

    @Scheduled(cron = "${iam.jobs.lifecycle-cron:0 5 * * * *}")
    void run() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            TenantContext.runAs(tenantId, () -> processTenant(tenantId));
        }
    }

    void processTenant(UUID tenantId) {
        LocalDate today = LocalDate.now();
        for (Employment e : tx.execute(s -> employments.findStartingBy(today))) {
            runSafely(() -> tx.executeWithoutResult(s -> workforce.activate(employments.findById(e.getId())
                    .orElseThrow())), "start", e);
        }
        for (Employment e : tx.execute(s -> employments.findEndedBefore(today))) {
            runSafely(() -> tx.executeWithoutResult(s -> workforce.completeTermination(employments.findById(e.getId())
                    .orElseThrow(), "end date reached")), "end", e);
        }
        tx.executeWithoutResult(s -> employments.findEndingOn(today.plusDays(14)).forEach(e -> events.publishEvent(
                new EngagementEndingSoon(tenantId, e.getIdentityId(), e.getSponsorIdentityId() != null
                        ? e.getSponsorIdentityId() : e.getManagerIdentityId(), e.getEndDate()))));
    }

    private void runSafely(Runnable r, String what, Employment e) {
        try {
            r.run();
        } catch (RuntimeException ex) {
            log.error("Lifecycle {} processing failed for employment {}: {}", what, e.getId(), ex.getMessage());
        }
    }
}
