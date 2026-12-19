package tech.bprr.iam.identity;

import java.time.Instant;
import java.util.UUID;

/** Read model of an identity exposed to other modules. */
public record IdentitySummary(UUID id, UUID tenantId, IdentityType type, LifecycleStatus status, String username,
                              String displayName, String givenName, String familyName, String email, String phone,
                              String locale, String externalSubject, boolean privileged, boolean mfaEnrolled,
                              Instant lastAuthenticatedAt, Instant createdAt) {
}
