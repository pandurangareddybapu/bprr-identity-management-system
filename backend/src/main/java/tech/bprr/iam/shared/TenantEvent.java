package tech.bprr.iam.shared;

import java.util.UUID;

/**
 * Marker for domain events owned by a tenant. Asynchronous module listeners receiving such an event run with the
 * event's tenant bound (see {@link tech.bprr.iam.shared.tenant.TenantEventListenerAspect}).
 */
public interface TenantEvent {

    UUID tenantId();
}
