package tech.bprr.iam.organization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "organization", name = "job_role")
public class JobRole extends TenantScopedEntity {

    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String title;
    @Column(name = "job_family")
    private String jobFamily;
    private boolean active = true;

    protected JobRole() {
    }

    JobRole(String code, String title, String jobFamily) {
        this.code = code;
        this.title = title;
        this.jobFamily = jobFamily;
    }

    void setActive(boolean active) { this.active = active; }

    public String getCode() { return code; }
    public String getTitle() { return title; }
    public String getJobFamily() { return jobFamily; }
    public boolean isActive() { return active; }
}
