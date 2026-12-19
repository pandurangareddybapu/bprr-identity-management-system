package tech.bprr.iam.identity.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import tech.bprr.iam.identity.LifecycleStatus;

interface IdentityRepository extends JpaRepository<Identity, UUID>, JpaSpecificationExecutor<Identity> {

    Optional<Identity> findByExternalSubject(String externalSubject);

    Optional<Identity> findByUsername(String username);

    boolean existsByUsername(String username);

    List<Identity> findByIdIn(Collection<UUID> ids);

    List<Identity> findByNormalizedNameAndIdNot(String normalizedName, UUID id);

    long countByStatusNot(LifecycleStatus status);

    @Query("select i.id from Identity i where i.status = tech.bprr.iam.identity.LifecycleStatus.ACTIVE")
    List<UUID> findActiveIds();

    @Query("""
            select i from Identity i where i.status = tech.bprr.iam.identity.LifecycleStatus.ACTIVE
              and i.type not in (tech.bprr.iam.identity.IdentityType.SERVICE_ACCOUNT,
                                 tech.bprr.iam.identity.IdentityType.WORKLOAD)
              and ((i.lastAuthenticatedAt is null and i.createdAt < :before) or i.lastAuthenticatedAt < :before)
            """)
    List<Identity> findDormant(Instant before);
}

interface IdentifierRepository extends JpaRepository<IdentityIdentifier, UUID> {

    List<IdentityIdentifier> findByIdentityIdOrderByCreatedAt(UUID identityId);

    Optional<IdentityIdentifier> findByTypeAndNormalizedValue(String type, String normalizedValue);

    List<IdentityIdentifier> findByNormalizedValueInAndIdentityIdNot(Collection<String> values, UUID identityId);

    Optional<IdentityIdentifier> findByIdAndIdentityId(UUID id, UUID identityId);
}

interface RelationshipRepository extends JpaRepository<IdentityRelationship, UUID> {

    List<IdentityRelationship> findByFromIdentityIdOrderByValidFromDesc(UUID fromIdentityId);

    List<IdentityRelationship> findByToIdentityIdOrderByValidFromDesc(UUID toIdentityId);

    List<IdentityRelationship> findByFromIdentityIdAndType(UUID fromIdentityId, IdentityRelationship.Type type);

    @Query("select r from IdentityRelationship r where r.fromIdentityId = :id or r.toIdentityId = :id")
    List<IdentityRelationship> findInvolving(UUID id);
}
