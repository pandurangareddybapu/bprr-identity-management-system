package tech.bprr.iam.identity;

import java.util.UUID;

/** Account operations delegated to Keycloak for an identity in the current tenant. */
public interface AccountOperations {

    /** Creates the account if needed and sends the invitation (verify email, set password, MFA) email. */
    void invite(UUID identityId);
}
