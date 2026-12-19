package tech.bprr.iam.application.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import tech.bprr.iam.application.ApplicationDirectory.EntitlementSummary;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** A grantable permission in a target application (group, role, profile...), identified by its external key. */
@Entity
@Table(schema = "application", name = "entitlement")
public class Entitlement extends TenantScopedEntity {

    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "external_key", nullable = false)
    private String externalKey;
    @Column(name = "display_name", nullable = false)
    private String displayName;
    private String description;
    private boolean privileged;
    private boolean active = true;

    protected Entitlement() {
    }

    Entitlement(UUID applicationId, String externalKey, String displayName, String description, boolean privileged) {
        this.applicationId = applicationId;
        this.externalKey = externalKey;
        this.displayName = displayName;
        this.description = description;
        this.privileged = privileged;
    }

    void update(String displayName, String description, Boolean privileged) {
        if (displayName != null) {
            this.displayName = displayName;
        }
        if (description != null) {
            this.description = description;
        }
        if (privileged != null) {
            this.privileged = privileged;
        }
    }

    void deactivate() { this.active = false; }

    EntitlementSummary toSummary() {
        return new EntitlementSummary(getId(), applicationId, externalKey, displayName, privileged, active);
    }

    public UUID getApplicationId() { return applicationId; }
    public String getExternalKey() { return externalKey; }
    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }
    public boolean isPrivileged() { return privileged; }
    public boolean isActive() { return active; }
}
