package tech.bprr.iam.organization.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.organization.OrganizationDirectory;
import tech.bprr.iam.shared.error.ApiException;

@Service
@Transactional
public class OrganizationService implements OrganizationDirectory {

    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private final OrgUnitRepository units;
    private final LocationRepository locations;
    private final JobRoleRepository jobRoles;
    private final IdentityDirectory identities;
    private final AuditLog audit;

    OrganizationService(OrgUnitRepository units, LocationRepository locations, JobRoleRepository jobRoles,
                        IdentityDirectory identities, AuditLog audit) {
        this.units = units;
        this.locations = locations;
        this.jobRoles = jobRoles;
        this.identities = identities;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- directory API

    @Override
    @Transactional(readOnly = true)
    public boolean unitExists(UUID id) {
        return units.existsById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> unitByCode(String code) {
        return units.findByCode(code).map(OrgUnit::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> locationByCode(String code) {
        return locations.findByCode(code).map(Location::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> jobRoleByCode(String code) {
        return jobRoles.findByCode(code).map(JobRole::getId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean locationExists(UUID id) {
        return locations.existsById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean jobRoleExists(UUID id) {
        return jobRoles.existsById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> managerOfUnit(UUID orgUnitId) {
        // Walk up the tree to the nearest unit with a manager.
        Optional<OrgUnit> unit = units.findById(orgUnitId);
        if (unit.isEmpty()) {
            return Optional.empty();
        }
        List<UUID> ancestry = unit.get().ancestry();
        for (int i = ancestry.size() - 1; i >= 0; i--) {
            Optional<UUID> m = units.findById(ancestry.get(i)).map(OrgUnit::getManagerIdentityId);
            if (m.isPresent()) {
                return m;
            }
        }
        return Optional.empty();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> pathOf(UUID orgUnitId) {
        return units.findById(orgUnitId).map(OrgUnit::ancestry).orElse(List.of());
    }

    // ---------------------------------------------------------------- units

    @Transactional(readOnly = true)
    public List<OrgUnit> tree() {
        return units.findAllByOrderByPath();
    }

    public OrgUnit createUnit(UUID parentId, OrgUnit.Type type, String name, String code, String costCenter,
                              UUID managerId) {
        validateCode(code);
        if (units.existsByCode(code)) {
            throw ApiException.conflict("code_exists", "Organisation unit code already exists");
        }
        OrgUnit parent = parentId == null ? null : units.findById(parentId)
                .orElseThrow(() -> ApiException.notFound("Organisation unit", parentId));
        if (parent == null && type != OrgUnit.Type.LEGAL_ENTITY && type != OrgUnit.Type.PARTNER_ORGANIZATION) {
            throw ApiException.rule("root_type", "Top-level units must be legal entities or partner organisations");
        }
        if (managerId != null) {
            identities.require(managerId);
        }
        OrgUnit unit = units.save(new OrgUnit(parent, type, name, code, costCenter, managerId));
        audit.record(AuditEntry.of("organization.unit_created", "org_unit", unit.getId()).detail("code", code)
                .detail("type", type).detail("parentId", parentId).build());
        return unit;
    }

    public OrgUnit updateUnit(UUID id, String name, String costCenter, UUID managerId) {
        OrgUnit unit = load(id);
        UUID previous = unit.getManagerIdentityId();
        if (managerId != null) {
            identities.require(managerId);
        }
        unit.update(name, costCenter, managerId);
        audit.record(AuditEntry.of("organization.unit_updated", "org_unit", id)
                .change("manager", previous, unit.getManagerIdentityId()).detail("name", name).build());
        return unit;
    }

    public OrgUnit move(UUID id, UUID newParentId) {
        OrgUnit unit = load(id);
        OrgUnit parent = newParentId == null ? null : load(newParentId);
        if (parent != null && (parent.getId().equals(id) || parent.getPath().startsWith(unit.getPath()))) {
            throw ApiException.rule("hierarchy_cycle", "A unit cannot be moved under itself or its descendants");
        }
        String oldPath = unit.getPath();
        List<OrgUnit> descendants = units.findDescendants(oldPath, id);
        unit.moveUnder(parent);
        descendants.forEach(d -> d.rebase(oldPath, unit.getPath()));
        audit.record(AuditEntry.of("organization.unit_moved", "org_unit", id).detail("newParentId", newParentId)
                .detail("descendantsUpdated", descendants.size()).build());
        return unit;
    }

    public void deactivate(UUID id) {
        OrgUnit unit = load(id);
        if (units.findByParentId(id).stream().anyMatch(c -> c.getStatus() == OrgUnit.Status.ACTIVE)) {
            throw ApiException.rule("has_children", "Deactivate or move child units first");
        }
        unit.setStatus(OrgUnit.Status.INACTIVE);
        audit.record(AuditEntry.of("organization.unit_deactivated", "org_unit", id).build());
    }

    // ---------------------------------------------------------------- locations and job roles

    @Transactional(readOnly = true)
    public List<Location> locations() {
        return locations.findAll();
    }

    public Location createLocation(String code, String name, String country, String region, String city,
                                   String timezone) {
        validateCode(code);
        if (locations.existsByCode(code)) {
            throw ApiException.conflict("code_exists", "Location code already exists");
        }
        try {
            Location l = locations.save(new Location(code, name, country, region, city, timezone));
            audit.record(AuditEntry.of("organization.location_created", "location", l.getId()).detail("code", code)
                    .build());
            return l;
        } catch (java.time.DateTimeException e) {
            throw ApiException.badRequest("invalid_timezone", "Unknown time zone " + timezone);
        }
    }

    @Transactional(readOnly = true)
    public List<JobRole> jobRoles() {
        return jobRoles.findAll();
    }

    public JobRole createJobRole(String code, String title, String family) {
        validateCode(code);
        if (jobRoles.existsByCode(code)) {
            throw ApiException.conflict("code_exists", "Job role code already exists");
        }
        JobRole j = jobRoles.save(new JobRole(code, title, family));
        audit.record(AuditEntry.of("organization.job_role_created", "job_role", j.getId()).detail("code", code)
                .build());
        return j;
    }

    private OrgUnit load(UUID id) {
        return units.findById(id).orElseThrow(() -> ApiException.notFound("Organisation unit", id));
    }

    private static void validateCode(String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            throw ApiException.badRequest("invalid_code", "Codes are 1-64 characters: letters, digits . _ -");
        }
    }
}
