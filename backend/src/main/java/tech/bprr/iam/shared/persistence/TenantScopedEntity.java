package tech.bprr.iam.shared.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/** Base for all tenant-owned business data. Hibernate filters and stamps {@code tenant_id} automatically. */
@MappedSuperclass
public abstract class TenantScopedEntity extends AuditableEntity {

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    public UUID getTenantId() {
        return tenantId;
    }
}
