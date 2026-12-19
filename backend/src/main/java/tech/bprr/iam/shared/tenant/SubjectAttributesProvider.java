package tech.bprr.iam.shared.tenant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * SPI giving organisation context for an identity (implemented by the lifecycle module). Used for delegated
 * administration scopes, approver resolution and policy attributes without creating module cycles.
 */
public interface SubjectAttributesProvider {

    Optional<UUID> managerOf(UUID identityId);

    Optional<UUID> sponsorOf(UUID identityId);

    Optional<UUID> orgUnitOf(UUID identityId);

    /** Org unit ids from the root down to (and including) the identity's unit. */
    List<UUID> orgUnitPathOf(UUID identityId);
}
