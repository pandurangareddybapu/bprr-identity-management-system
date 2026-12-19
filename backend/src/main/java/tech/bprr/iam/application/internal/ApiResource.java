package tech.bprr.iam.application.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** An API protected by tokens with a dedicated audience. */
@Entity
@Table(schema = "application", name = "api_resource")
public class ApiResource extends TenantScopedEntity {

    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(nullable = false)
    private String audience;
    private String description;

    protected ApiResource() {
    }

    ApiResource(UUID applicationId, String audience, String description) {
        this.applicationId = applicationId;
        this.audience = audience;
        this.description = description;
    }

    public UUID getApplicationId() { return applicationId; }
    public String getAudience() { return audience; }
    public String getDescription() { return description; }
}
