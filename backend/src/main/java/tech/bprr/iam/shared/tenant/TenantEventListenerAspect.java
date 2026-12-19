package tech.bprr.iam.shared.tenant;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tech.bprr.iam.shared.TenantEvent;

/**
 * Binds the event's tenant around asynchronous module listeners. Ordered before the transaction interceptor so
 * the Hibernate session is opened for the correct tenant.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TenantEventListenerAspect {

    @Around("@annotation(org.springframework.modulith.events.ApplicationModuleListener) "
            + "|| @annotation(org.springframework.transaction.event.TransactionalEventListener) "
            + "|| @annotation(org.springframework.context.event.EventListener)")
    public Object bindTenant(ProceedingJoinPoint pjp) throws Throwable {
        Object[] args = pjp.getArgs();
        if (args.length == 1 && args[0] instanceof TenantEvent event && event.tenantId() != null) {
            var previous = TenantContext.current().orElse(null);
            TenantContext.set(event.tenantId());
            try {
                return pjp.proceed();
            } finally {
                if (previous == null) {
                    TenantContext.clear();
                } else {
                    TenantContext.set(previous);
                }
            }
        }
        return pjp.proceed();
    }
}
