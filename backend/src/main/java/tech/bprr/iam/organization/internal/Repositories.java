package tech.bprr.iam.organization.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface OrgUnitRepository extends JpaRepository<OrgUnit, UUID> {

    Optional<OrgUnit> findByCode(String code);

    boolean existsByCode(String code);

    List<OrgUnit> findAllByOrderByPath();

    List<OrgUnit> findByParentId(UUID parentId);

    @Query("select o from OrgUnit o where o.path like concat(:prefix, '%') and o.id <> :id")
    List<OrgUnit> findDescendants(String prefix, UUID id);
}

interface LocationRepository extends JpaRepository<Location, UUID> {

    Optional<Location> findByCode(String code);

    boolean existsByCode(String code);
}

interface JobRoleRepository extends JpaRepository<JobRole, UUID> {

    Optional<JobRole> findByCode(String code);

    boolean existsByCode(String code);
}
