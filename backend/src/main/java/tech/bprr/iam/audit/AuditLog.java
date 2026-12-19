package tech.bprr.iam.audit;

import java.util.UUID;

/** Module API for writing audit events. */
public interface AuditLog {

    /** Records within the caller's transaction (atomic with the audited change) for the current tenant. */
    void record(AuditEntry entry);

    /** Records for an explicit tenant within the caller's transaction (platform operations). */
    void record(UUID tenantId, AuditEntry entry);

    /** Records in an independent transaction; used for denied/failed attempts that roll back. */
    void recordIndependently(UUID tenantId, AuditEntry entry);

    /** Tenant id used for platform-level events not owned by a tenant. */
    UUID PLATFORM_TENANT = new UUID(0L, 0L);
}
