package tech.bprr.iam.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;

final class IdentityDtos {

    private IdentityDtos() {
    }

    record IdentityResponse(UUID id, IdentityType type, LifecycleStatus status, String username, String displayName,
                            String givenName, String familyName, String email, String phone, String locale,
                            String timezone, boolean privileged, String verificationState, boolean mfaEnrolled,
                            boolean accountLinked, Instant lastAuthenticatedAt, UUID mergedIntoId,
                            Map<String, Object> attributes, Instant createdAt, Instant updatedAt, long version) {
    }

    record CreateIdentityRequest(@NotNull IdentityType type,
                                 @NotBlank @Size(max = 255) String username,
                                 @Size(max = 100) String givenName,
                                 @Size(max = 100) String familyName,
                                 @Size(max = 200) String displayName,
                                 @Email @Size(max = 320) String email,
                                 @Pattern(regexp = "^\\+?[0-9 ()-]{6,20}$") String phone,
                                 @Size(max = 16) String locale,
                                 @Size(max = 64) String timezone,
                                 LifecycleStatus initialStatus,
                                 Map<String, Object> attributes,
                                 Map<@NotBlank String, @NotBlank String> identifiers,
                                 boolean sendInvitation) {
    }

    record UpdateProfileRequest(@Size(max = 100) String givenName,
                                @Size(max = 100) String familyName,
                                @Size(max = 200) String displayName,
                                @Email @Size(max = 320) String email,
                                @Pattern(regexp = "^\\+?[0-9 ()-]{6,20}$") String phone,
                                @Size(max = 16) String locale,
                                @Size(max = 64) String timezone,
                                Map<String, Object> attributes) {
    }

    record SelfProfileRequest(@Size(max = 200) String displayName,
                              @Pattern(regexp = "^\\+?[0-9 ()-]{6,20}$") String phone,
                              @Size(max = 16) String locale,
                              @Size(max = 64) String timezone) {
    }

    enum LifecycleAction { ACTIVATE, SUSPEND, LOCK, UNLOCK, DISABLE, ENABLE, TERMINATE, REHIRE }

    record LifecycleRequest(@NotNull LifecycleAction action, @NotBlank @Size(max = 500) String reason) {
    }

    record IdentifierRequest(@NotBlank String type, @NotBlank @Size(max = 320) String value) {
    }

    record IdentifierResponse(UUID id, String type, String value, boolean primary, Instant verifiedAt) {
    }

    record RelationshipRequest(@NotNull UUID toIdentityId, @NotNull String type, Instant validFrom,
                               Instant validUntil) {
    }

    record RelationshipResponse(UUID id, UUID fromIdentityId, UUID toIdentityId, String type, Instant validFrom,
                                Instant validUntil) {
    }

    record ManagerRequest(UUID managerId) {
    }

    record RecoveryRequest(boolean resetMfa) {
    }

    record MergeRequest(@NotNull UUID survivorId, @NotNull UUID duplicateId, @NotBlank @Size(max = 500) String reason) {
    }

    record BulkStatusRequest(@NotEmpty @Size(max = 1000) List<UUID> identityIds, @NotNull LifecycleAction action,
                             @NotBlank @Size(max = 500) String reason) {
    }

    record VerificationRequest(@NotNull String state) {
    }
}
