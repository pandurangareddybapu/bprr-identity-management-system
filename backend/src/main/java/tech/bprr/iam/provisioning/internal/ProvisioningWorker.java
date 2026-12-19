package tech.bprr.iam.provisioning.internal;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.provisioning.ProvisioningEvents.ProvisioningJobFailed;
import tech.bprr.iam.provisioning.connector.ConnectorException;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.CorrelationIdFilter;

/** Executes provisioning jobs with retry/backoff; jobs exhausting retries land in the DEAD (failure) queue. */
@Component
class ProvisioningWorker {

    private static final Logger log = LoggerFactory.getLogger(ProvisioningWorker.class);

    private final JobQueue queue;
    private final ProvisioningService service;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final MeterRegistry metrics;

    ProvisioningWorker(JobQueue queue, ProvisioningService service, TransactionTemplate tx,
                       ApplicationEventPublisher events, MeterRegistry metrics) {
        this.queue = queue;
        this.service = service;
        this.tx = tx;
        this.events = events;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${iam.jobs.provisioning-poll-interval:PT5S}")
    void poll() {
        List<JobQueue.Claimed> claimed = tx.execute(s -> queue.claim(20));
        if (claimed == null) {
            return;
        }
        for (JobQueue.Claimed job : claimed) {
            process(job);
        }
    }

    @Scheduled(fixedDelayString = "PT5M")
    void releaseStale() {
        Integer n = tx.execute(s -> queue.releaseStale(Duration.ofMinutes(15)));
        if (n != null && n > 0) {
            log.warn("Released {} stale provisioning jobs", n);
        }
    }

    void process(JobQueue.Claimed job) {
        MDC.put(CorrelationIdFilter.MDC_KEY, job.correlationId());
        TenantContext.set(job.tenantId());
        try {
            Map<String, Object> result = tx.execute(s -> service.execute(job.connectorId(), job.identityId(),
                    ProvisioningJob.Operation.valueOf(job.operation())));
            tx.executeWithoutResult(s -> queue.succeed(job.id(), result));
            metrics.counter("bprr.provisioning.jobs", "outcome", "success", "operation", job.operation()).increment();
        } catch (ConnectorException e) {
            fail(job, e.getMessage(), e.retryable());
        } catch (RuntimeException e) {
            log.error("Provisioning job {} failed unexpectedly", job.id(), e);
            fail(job, "Unexpected error: " + e.getClass().getSimpleName() + ": " + e.getMessage(), true);
        } finally {
            TenantContext.clear();
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }

    private void fail(JobQueue.Claimed job, String error, boolean retryable) {
        Boolean dead = tx.execute(s -> {
            boolean d = queue.fail(job.id(), job.attempts(), error, retryable);
            events.publishEvent(new ProvisioningJobFailed(job.tenantId(), job.id(), job.connectorId(),
                    job.identityId(), error, d));
            return d;
        });
        metrics.counter("bprr.provisioning.jobs", "outcome", Boolean.TRUE.equals(dead) ? "dead" : "retry",
                "operation", job.operation()).increment();
        log.warn("Provisioning job {} attempt {} failed (dead={}): {}", job.id(), job.attempts(), dead, error);
    }
}
