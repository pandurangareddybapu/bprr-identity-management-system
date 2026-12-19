package tech.bprr.iam.organization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Node in the organisation tree. {@code path} is a materialised path of ancestor ids ("/a/b/c/"). */
@Entity
@Table(schema = "organization", name = "org_unit")
public class OrgUnit extends TenantScopedEntity {

    public enum Type { LEGAL_ENTITY, SUBSIDIARY, BUSINESS_UNIT, DEPARTMENT, TEAM, PARTNER_ORGANIZATION }
    public enum Status { ACTIVE, INACTIVE }

    @Column(name = "parent_id")
    private UUID parentId;
    @Enumerated(EnumType.STRING)
    @Column(name = "unit_type", nullable = false)
    private Type type;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String code;
    @Column(name = "cost_center")
    private String costCenter;
    @Column(name = "manager_identity_id")
    private UUID managerIdentityId;
    @Column(nullable = false)
    private String path;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    protected OrgUnit() {
    }

    OrgUnit(OrgUnit parent, Type type, String name, String code, String costCenter, UUID managerIdentityId) {
        this.parentId = parent == null ? null : parent.getId();
        this.type = type;
        this.name = name;
        this.code = code;
        this.costCenter = costCenter;
        this.managerIdentityId = managerIdentityId;
        this.path = (parent == null ? "/" : parent.getPath()) + getId() + "/";
    }

    void update(String name, String costCenter, UUID managerIdentityId) {
        if (name != null) {
            this.name = name;
        }
        if (costCenter != null) {
            this.costCenter = costCenter;
        }
        if (managerIdentityId != null) {
            this.managerIdentityId = managerIdentityId;
        }
    }

    void moveUnder(OrgUnit parent) {
        this.parentId = parent == null ? null : parent.getId();
        this.path = (parent == null ? "/" : parent.getPath()) + getId() + "/";
    }

    void rebase(String oldPrefix, String newPrefix) {
        this.path = newPrefix + path.substring(oldPrefix.length());
    }

    void setStatus(Status status) { this.status = status; }

    List<UUID> ancestry() {
        return Arrays.stream(path.split("/")).filter(s -> !s.isEmpty()).map(UUID::fromString).toList();
    }

    public UUID getParentId() { return parentId; }
    public Type getType() { return type; }
    public String getName() { return name; }
    public String getCode() { return code; }
    public String getCostCenter() { return costCenter; }
    public UUID getManagerIdentityId() { return managerIdentityId; }
    public String getPath() { return path; }
    public Status getStatus() { return status; }
}
