package tech.bprr.iam.workflow;

import java.time.Instant;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.shared.TenantEvent;

public final class WorkflowEvents {

    private WorkflowEvents() {
    }

    public enum Outcome { APPROVED, REJECTED, CANCELLED, EXPIRED }

    public record ApprovalTaskAssigned(UUID tenantId, UUID taskId, UUID processId, UUID assigneeId, String title,
                                       Instant dueAt, boolean escalated) implements TenantEvent {
    }

    public record ApprovalTaskReminder(UUID tenantId, UUID taskId, UUID assigneeId, String title, Instant dueAt)
            implements TenantEvent {
    }

    @Externalized("bprr.iam.workflow::#{tenantId()}")
    public record ApprovalProcessCompleted(UUID tenantId, UUID processId, String subjectType, UUID subjectId,
                                           Outcome outcome, UUID requesterId, String comment) implements TenantEvent {
    }
}
