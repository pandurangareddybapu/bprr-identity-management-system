package tech.bprr.iam.shared.security;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The authenticated principal for a request, resolved from a validated access token plus BPRR's own
 * authorization data. {@code identityId} is null only for platform operators who have no tenant identity.
 *
 * @param scopedPermissions permission -> org unit ids where it applies (delegated administration).
 */
public record CurrentActor(UUID tenantId, UUID identityId, String subject, String username, Set<String> permissions,
                           Map<String, Set<UUID>> scopedPermissions, boolean platformOperator, Set<String> amr,
                           String acr, String clientId) {

    public boolean has(String permission) {
        return permissions.contains(permission);
    }

    public boolean strongAuthentication() {
        return amr.contains("otp") || amr.contains("webauthn") || amr.contains("hwk") || amr.contains("mfa")
                || (acr != null && (acr.equals("2") || acr.equalsIgnoreCase("gold") || acr.contains("mfa")));
    }
}
