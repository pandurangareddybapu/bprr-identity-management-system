package tech.bprr.iam.authorization.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PermissionRepository extends JpaRepository<Permission, UUID> {

    Optional<Permission> findByKey(String key);

    List<Permission> findByIdIn(Collection<UUID> ids);

    List<Permission> findByKeyIn(Collection<String> keys);

    List<Permission> findAllByOrderByKey();
}

interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByName(String name);

    boolean existsByName(String name);

    List<Role> findByIdIn(Collection<UUID> ids);

    List<Role> findByApplicationId(UUID applicationId);

    List<Role> findByPrivilegedTrue();

    List<Role> findByStatusAndRequestableTrueOrderByName(Role.Status status);

    @Query("select r from Role r where (:q is null or lower(r.name) like lower(concat('%', cast(:q as string), '%')))")
    Page<Role> search(String q, Pageable pageable);

    @Query("select r from Role r join r.inheritsRoleIds i where i = :roleId")
    List<Role> findInheritors(UUID roleId);

    @Query("select r from Role r join r.permissionIds p where p in :permissionIds")
    List<Role> findByAnyPermission(Collection<UUID> permissionIds);
}

interface AssignmentRepository extends JpaRepository<RoleAssignment, UUID> {

    List<RoleAssignment> findByIdentityIdAndStatus(UUID identityId, RoleAssignment.Status status);

    List<RoleAssignment> findByIdentityIdOrderByCreatedAtDesc(UUID identityId);

    List<RoleAssignment> findByRoleIdInAndStatus(Collection<UUID> roleIds, RoleAssignment.Status status);

    List<RoleAssignment> findByIdentityIdAndSourceAndStatus(UUID identityId,
                                                            tech.bprr.iam.authorization.AuthorizationService.AssignmentSource source,
                                                            RoleAssignment.Status status);

    @Query("select a from RoleAssignment a where a.status = 'ACTIVE' and a.validUntil is not null and a.validUntil <= :now")
    List<RoleAssignment> findExpired(Instant now);

    long countByRoleIdAndStatus(UUID roleId, RoleAssignment.Status status);

    List<RoleAssignment> findByStatus(RoleAssignment.Status status);
}

interface SodRuleRepository extends JpaRepository<SodRule, UUID> {

    List<SodRule> findByActiveTrue();

    boolean existsByName(String name);
}

interface SodExceptionRepository extends JpaRepository<SodException, UUID> {

    List<SodException> findByIdentityIdAndExpiresAtAfter(UUID identityId, Instant now);
}

interface JitEligibilityRepository extends JpaRepository<JitEligibility, UUID> {

    List<JitEligibility> findByIdentityId(UUID identityId);

    Optional<JitEligibility> findByIdentityIdAndRoleId(UUID identityId, UUID roleId);
}

interface PolicyDocumentRepository extends JpaRepository<PolicyDocument, UUID> {

    Optional<PolicyDocument> findByNameAndStatus(String name, PolicyDocument.Status status);

    List<PolicyDocument> findByNameOrderByDocVersionDesc(String name);

    @Query("select coalesce(max(p.docVersion), 0) from PolicyDocument p where p.name = :name")
    int maxVersion(String name);
}
