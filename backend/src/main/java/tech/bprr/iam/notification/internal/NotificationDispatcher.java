package tech.bprr.iam.notification.internal;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantContext;

@Component
class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final NotificationService service;
    private final TransactionTemplate tx;

    NotificationDispatcher(NotificationService service, TransactionTemplate tx) {
        this.service = service;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${iam.jobs.notification-interval:PT10S}")
    void dispatch() {
        List<NotificationService.Due> due = tx.execute(s -> service.claimDue(50));
        if (due == null) {
            return;
        }
        for (NotificationService.Due d : due) {
            TenantContext.set(d.tenantId());
            try {
                tx.executeWithoutResult(s -> service.deliver(d.id()));
            } catch (RuntimeException e) {
                log.warn("Notification {} delivery error: {}", d.id(), e.getMessage());
            } finally {
                TenantContext.clear();
            }
        }
    }
}
