package tech.bprr.iam.lifecycle;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.modulith.events.Externalized;
import tech.bprr.iam.shared.TenantEvent;

public final class LifecycleEvents {

    private LifecycleEvents() {
    }

    @Externalized("bprr.iam.lifecycle::#{tenantId()}")
    public record Joiner(UUID tenantId, UUID identityId, String workerType, LocalDate startDate, UUID managerId)
            implements TenantEvent {
    }

    @Externalized("bprr.iam.lifecycle::#{tenantId()}")
    public record Mover(UUID tenantId, UUID identityId, Set<String> changes, UUID previousManagerId,
                        UUID newManagerId) implements TenantEvent {
    }

    @Externalized("bprr.iam.lifecycle::#{tenantId()}")
    public record Leaver(UUID tenantId, UUID identityId, LocalDate endDate, UUID managerId) implements TenantEvent {
    }

    /** Contract/guest access ends soon; the sponsor (or manager) should extend or let it lapse. */
    public record EngagementEndingSoon(UUID tenantId, UUID identityId, UUID sponsorOrManagerId, LocalDate endDate)
            implements TenantEvent {
    }
}
