package tech.bprr.iam.shared.tenant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** SPI implemented by the tenant module; lets other modules iterate tenants without depending on it. */
public interface TenantRegistry {

    List<UUID> activeTenantIds();

    Optional<TenantInfo> find(UUID tenantId);

    Optional<TenantInfo> findByRealm(String realm);

    Optional<TenantInfo> findBySlug(String slug);

    default TenantInfo require(UUID tenantId) {
        return find(tenantId).orElseThrow(() -> new IllegalStateException("Unknown tenant " + tenantId));
    }

    record TenantInfo(UUID id, String slug, String realm, String status, TenantPolicy policy,
                      String defaultIdentityType) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    /** Tenant-level security and governance parameters. */
    record TenantPolicy(int auditRetentionDays, int dormantAfterDays, int maxConcurrentSessions,
                        boolean mfaRequired, boolean allowLocalhostRedirects, int maxIdentities,
                        int breakGlassMaxMinutes) {
        public static TenantPolicy defaults() {
            return new TenantPolicy(2555, 90, 5, true, false, 100_000, 240);
        }
    }
}
