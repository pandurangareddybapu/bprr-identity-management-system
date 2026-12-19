package tech.bprr.iam.governance;

import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.TenantEvent;

public final class GovernanceEvents {

    private GovernanceEvents() {
    }

    public record ReviewAssigned(UUID tenantId, UUID reviewId, UUID reviewerId, String name, int items,
                                 Instant dueAt) implements TenantEvent {
    }

    public record FindingOpened(UUID tenantId, UUID findingId, String type, String severity, String summary)
            implements TenantEvent {
    }
}
