package tech.bprr.iam.application.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ApplicationRepository extends JpaRepository<Application, UUID> {

    boolean existsByName(String name);

    Page<Application> findByStatusNot(Application.Status status, Pageable pageable);

    Page<Application> findByOwnerIdentityId(UUID ownerIdentityId, Pageable pageable);

    @Query("select a from Application a where lower(a.name) like lower(concat('%', :q, '%'))")
    Page<Application> search(String q, Pageable pageable);
}

interface ClientRepository extends JpaRepository<ApplicationClient, UUID> {

    List<ApplicationClient> findByApplicationId(UUID applicationId);

    Optional<ApplicationClient> findByIdAndApplicationId(UUID id, UUID applicationId);

    Optional<ApplicationClient> findByExternalClientId(String externalClientId);

    boolean existsByExternalClientId(String externalClientId);

    @Query("select c from ApplicationClient c where c.enabled = true and c.secretRotatedAt < :before")
    List<ApplicationClient> findSecretsOlderThan(Instant before);
}

interface ApiResourceRepository extends JpaRepository<ApiResource, UUID> {

    List<ApiResource> findByApplicationId(UUID applicationId);

    boolean existsByAudience(String audience);
}

interface ApiScopeRepository extends JpaRepository<ApiScope, UUID> {

    List<ApiScope> findByApiResourceIdIn(Collection<UUID> resourceIds);

    boolean existsByName(String name);
}

interface EntitlementRepository extends JpaRepository<Entitlement, UUID> {

    List<Entitlement> findByApplicationIdOrderByDisplayName(UUID applicationId);

    List<Entitlement> findByIdIn(Collection<UUID> ids);

    boolean existsByApplicationIdAndExternalKey(UUID applicationId, String externalKey);
}
