package tech.bprr.iam.organization;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module API: organisation lookups for the current tenant. */
public interface OrganizationDirectory {

    boolean unitExists(UUID orgUnitId);

    Optional<UUID> unitByCode(String code);

    Optional<UUID> locationByCode(String code);

    Optional<UUID> jobRoleByCode(String code);

    boolean locationExists(UUID locationId);

    boolean jobRoleExists(UUID jobRoleId);

    Optional<UUID> managerOfUnit(UUID orgUnitId);

    /** Ids from the root to the given unit, inclusive. */
    List<UUID> pathOf(UUID orgUnitId);
}
