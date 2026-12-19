package tech.bprr.iam.lifecycle.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Employee/contractor/vendor/guest engagement (spec: Employee entity) linked to exactly one identity. */
@Entity
@Table(schema = "lifecycle", name = "employment")
public class Employment extends TenantScopedEntity {

    public enum WorkerType { EMPLOYEE, CONTRACTOR, VENDOR, GUEST, INTERN }
    public enum Status { PRE_HIRE, ACTIVE, ON_LEAVE, TERMINATED }

    @Column(name = "identity_id", nullable = false, updatable = false)
    private UUID identityId;
    @Column(name = "employee_number", nullable = false)
    private String employeeNumber;
    @Enumerated(EnumType.STRING)
    @Column(name = "worker_type", nullable = false)
    private WorkerType workerType;
    @Column(name = "org_unit_id")
    private UUID orgUnitId;
    @Column(name = "location_id")
    private UUID locationId;
    @Column(name = "job_role_id")
    private UUID jobRoleId;
    @Column(name = "manager_identity_id")
    private UUID managerIdentityId;
    @Column(name = "sponsor_identity_id")
    private UUID sponsorIdentityId;
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;
    @Column(name = "end_date")
    private LocalDate endDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "hr_source")
    private String hrSource;
    @Column(name = "hr_record_hash")
    private String hrRecordHash;

    protected Employment() {
    }

    Employment(UUID identityId, String employeeNumber, WorkerType workerType, LocalDate startDate, String hrSource) {
        this.identityId = identityId;
        this.employeeNumber = employeeNumber;
        this.workerType = workerType;
        this.startDate = startDate;
        this.hrSource = hrSource;
        this.status = startDate.isAfter(LocalDate.now()) ? Status.PRE_HIRE : Status.ACTIVE;
    }

    void assign(UUID orgUnitId, UUID locationId, UUID jobRoleId, UUID managerId, UUID sponsorId) {
        this.orgUnitId = orgUnitId;
        this.locationId = locationId;
        this.jobRoleId = jobRoleId;
        this.managerIdentityId = managerId;
        this.sponsorIdentityId = sponsorId;
    }

    void setWorkerType(WorkerType t) { this.workerType = t; }
    void setStartDate(LocalDate d) { this.startDate = d; }
    void setEndDate(LocalDate d) { this.endDate = d; }
    void setStatus(Status s) { this.status = s; }
    void setHrRecordHash(String h) { this.hrRecordHash = h; }

    public UUID getIdentityId() { return identityId; }
    public String getEmployeeNumber() { return employeeNumber; }
    public WorkerType getWorkerType() { return workerType; }
    public UUID getOrgUnitId() { return orgUnitId; }
    public UUID getLocationId() { return locationId; }
    public UUID getJobRoleId() { return jobRoleId; }
    public UUID getManagerIdentityId() { return managerIdentityId; }
    public UUID getSponsorIdentityId() { return sponsorIdentityId; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public Status getStatus() { return status; }
    public String getHrSource() { return hrSource; }
    public String getHrRecordHash() { return hrRecordHash; }
}
