package tech.bprr.iam.authorization;

import java.util.UUID;

/** Seeds a tenant's system permission catalog and built-in roles during onboarding. Idempotent. */
public interface AuthorizationBootstrap {

    /** @return id of the built-in Tenant Administrator role */
    UUID seedTenant();

    /** Grants the tenant administrator role to the first administrator. */
    void grantTenantAdministrator(UUID identityId);
}
