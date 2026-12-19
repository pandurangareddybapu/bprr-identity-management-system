package tech.bprr.iam.identity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Module API of the identity registry, scoped to the current tenant. */
public interface IdentityDirectory {

    Optional<IdentitySummary> find(UUID identityId);

    IdentitySummary require(UUID identityId);

    List<IdentitySummary> findAll(Collection<UUID> identityIds);

    Optional<IdentitySummary> findBySubject(String externalSubject);

    Optional<IdentitySummary> findByIdentifier(String type, String value);

    IdentitySummary create(CreateIdentity command);

    void updateProfile(UUID identityId, ProfileUpdate update);

    void changeStatus(UUID identityId, LifecycleStatus target, String reason);

    /** Replaces the current MANAGER relationship (null clears it). */
    void setManager(UUID identityId, UUID managerId);

    Optional<UUID> managerOf(UUID identityId);

    void recordAuthentication(UUID identityId, Instant at);

    void setMfaEnrolled(UUID identityId, boolean enrolled);

    void setPrivileged(UUID identityId, boolean privileged);

    /** Binds a Keycloak subject (user or service-account user id) to an identity. */
    void linkExternalSubject(UUID identityId, String subject);

    /** Links a token subject to an identity on first login (federated or self-registered users). */
    IdentitySummary linkOrCreateFromToken(String subject, String username, String email, String givenName,
                                          String familyName, IdentityType defaultType);

    /** Ids of all ACTIVE identities in the tenant. */
    List<UUID> activeIdentityIds();

    /** Active, interactive identities not authenticated since {@code before}. */
    List<IdentitySummary> dormantSince(Instant before);

    /** Irreversibly removes personal data (data subject erasure) while keeping the pseudonymous id. */
    void anonymize(UUID identityId, String reason);

    Map<String, Object> exportPersonalData(UUID identityId);

    record CreateIdentity(IdentityType type, String username, String givenName, String familyName,
                          String displayName, String email, String phone, String locale, String timezone,
                          LifecycleStatus initialStatus, Map<String, Object> attributes,
                          Map<String, String> identifiers) {
    }

    record ProfileUpdate(String givenName, String familyName, String displayName, String email, String phone,
                         String locale, String timezone, Map<String, Object> attributes) {
    }
}
