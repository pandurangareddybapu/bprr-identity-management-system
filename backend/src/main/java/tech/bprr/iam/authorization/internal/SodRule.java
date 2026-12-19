package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Set;
import java.util.UUID;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Separation-of-duties constraint: holding both roles (directly or via inheritance) is a conflict. */
@Entity
@Table(schema = "authz", name = "sod_rule")
public class SodRule extends TenantScopedEntity {

    static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    @Column(nullable = false)
    private String name;
    private String description;
    @Column(name = "role_a_id", nullable = false)
    private UUID roleAId;
    @Column(name = "role_b_id", nullable = false)
    private UUID roleBId;
    @Column(nullable = false)
    private String severity;
    @Column(name = "mitigation_allowed")
    private boolean mitigationAllowed;
    private boolean active = true;

    protected SodRule() {
    }

    SodRule(String name, String description, UUID roleAId, UUID roleBId, String severity, boolean mitigationAllowed) {
        if (!SEVERITIES.contains(severity)) {
            throw ApiException.badRequest("invalid_severity", "Severity must be one of " + SEVERITIES);
        }
        if (roleAId.equals(roleBId)) {
            throw ApiException.badRequest("invalid_rule", "A rule needs two different roles");
        }
        this.name = name;
        this.description = description;
        this.roleAId = roleAId;
        this.roleBId = roleBId;
        this.severity = severity;
        this.mitigationAllowed = mitigationAllowed;
    }

    void setActive(boolean active) { this.active = active; }

    UUID other(UUID roleId) {
        return roleId.equals(roleAId) ? roleBId : roleId.equals(roleBId) ? roleAId : null;
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public UUID getRoleAId() { return roleAId; }
    public UUID getRoleBId() { return roleBId; }
    public String getSeverity() { return severity; }
    public boolean isMitigationAllowed() { return mitigationAllowed; }
    public boolean isActive() { return active; }
}
