package tech.bprr.iam.tenant.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface TenantRepository extends JpaRepository<Tenant, UUID> {

    Optional<Tenant> findBySlug(String slug);

    Optional<Tenant> findByRealm(String realm);

    Optional<Tenant> findByPrimaryDomain(String domain);

    boolean existsBySlug(String slug);

    List<Tenant> findByStatus(Tenant.Status status);
}

interface TenantDomainRepository extends JpaRepository<TenantDomain, UUID> {

    List<TenantDomain> findByTenantId(UUID tenantId);

    Optional<TenantDomain> findByDomain(String domain);
}
