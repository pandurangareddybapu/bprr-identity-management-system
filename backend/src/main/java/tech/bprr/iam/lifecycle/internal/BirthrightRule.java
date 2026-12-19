package tech.bprr.iam.lifecycle.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.List;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Grants a role automatically to workers matching all non-null criteria. */
@Entity
@Table(schema = "lifecycle", name = "birthright_rule")
public class BirthrightRule extends TenantScopedEntity {

    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(name = "worker_type")
    private Employment.WorkerType workerType;
    @Column(name = "org_unit_id")
    private UUID orgUnitId;
    @Column(name = "include_sub_units")
    private boolean includeSubUnits = true;
    @Column(name = "job_role_id")
    private UUID jobRoleId;
    @Column(name = "location_id")
    private UUID locationId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    private boolean active = true;

    protected BirthrightRule() {
    }

    BirthrightRule(String name, Employment.WorkerType workerType, UUID orgUnitId, boolean includeSubUnits,
                   UUID jobRoleId, UUID locationId, UUID roleId) {
        this.name = name;
        this.workerType = workerType;
        this.orgUnitId = orgUnitId;
        this.includeSubUnits = includeSubUnits;
        this.jobRoleId = jobRoleId;
        this.locationId = locationId;
        this.roleId = roleId;
    }

    boolean matches(Employment e, List<UUID> orgPath) {
        if (!active || e.getStatus() == Employment.Status.TERMINATED) {
            return false;
        }
        if (workerType != null && workerType != e.getWorkerType()) {
            return false;
        }
        if (orgUnitId != null) {
            boolean inUnit = includeSubUnits ? orgPath.contains(orgUnitId) : orgUnitId.equals(e.getOrgUnitId());
            if (!inUnit) {
                return false;
            }
        }
        if (jobRoleId != null && !jobRoleId.equals(e.getJobRoleId())) {
            return false;
        }
        return locationId == null || locationId.equals(e.getLocationId());
    }

    void setActive(boolean active) { this.active = active; }

    public String getName() { return name; }
    public Employment.WorkerType getWorkerType() { return workerType; }
    public UUID getOrgUnitId() { return orgUnitId; }
    public boolean isIncludeSubUnits() { return includeSubUnits; }
    public UUID getJobRoleId() { return jobRoleId; }
    public UUID getLocationId() { return locationId; }
    public UUID getRoleId() { return roleId; }
    public boolean isActive() { return active; }
}
