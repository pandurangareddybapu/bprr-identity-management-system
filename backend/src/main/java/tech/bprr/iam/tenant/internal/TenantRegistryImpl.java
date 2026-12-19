package tech.bprr.iam.tenant.internal;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/** Cached tenant lookups backing token issuer resolution and background jobs. */
@Component
public class TenantRegistryImpl implements TenantRegistry {

    private final TenantRepository tenants;
    private final TransactionTemplate tx;
    private final LoadingCache<String, Map<UUID, TenantInfo>> cache;

    TenantRegistryImpl(TenantRepository tenants, TransactionTemplate tx) {
        this.tenants = tenants;
        this.tx = tx;
        this.cache = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(30)).build(k -> load());
    }

    private Map<UUID, TenantInfo> load() {
        return tx.execute(s -> tenants.findAll().stream().map(t -> new TenantInfo(t.getId(), t.getSlug(),
                        t.getRealm(), t.getStatus().name(), t.getPolicy(), t.getDefaultIdentityType()))
                .collect(Collectors.toMap(TenantInfo::id, Function.identity())));
    }

    private Map<UUID, TenantInfo> all() {
        return cache.get("all");
    }

    public void evict() {
        cache.invalidateAll();
    }

    @Override
    public List<UUID> activeTenantIds() {
        return all().values().stream().filter(TenantInfo::active).map(TenantInfo::id).toList();
    }

    @Override
    public Optional<TenantInfo> find(UUID tenantId) {
        TenantInfo info = all().get(tenantId);
        if (info == null) {
            // A miss may be a tenant created after the last refresh (e.g. during onboarding): reload once.
            evict();
            info = all().get(tenantId);
        }
        return Optional.ofNullable(info);
    }

    @Override
    public Optional<TenantInfo> findByRealm(String realm) {
        return all().values().stream().filter(t -> t.realm().equals(realm)).findFirst();
    }

    @Override
    public Optional<TenantInfo> findBySlug(String slug) {
        return all().values().stream().filter(t -> t.slug().equals(slug)).findFirst();
    }
}
