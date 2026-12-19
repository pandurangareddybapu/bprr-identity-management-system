package tech.bprr.iam.application;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module API for application and entitlement lookups (current tenant). */
public interface ApplicationDirectory {

    Optional<ApplicationSummary> find(UUID applicationId);

    ApplicationSummary require(UUID applicationId);

    Optional<EntitlementSummary> findEntitlement(UUID entitlementId);

    List<EntitlementSummary> entitlements(Collection<UUID> entitlementIds);

    List<EntitlementSummary> entitlementsOf(UUID applicationId);

    Optional<UUID> serviceIdentityForClient(String externalClientId);

    record ApplicationSummary(UUID id, String name, UUID ownerIdentityId, String protocol, String status,
                              String riskTier) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    record EntitlementSummary(UUID id, UUID applicationId, String externalKey, String displayName,
                              boolean privileged, boolean active) {
    }
}
