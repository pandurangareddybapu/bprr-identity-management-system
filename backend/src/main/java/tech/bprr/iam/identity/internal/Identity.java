package tech.bprr.iam.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.Normalizer;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Aggregate root of the identity registry. The id is immutable and never reused. */
@Entity
@Table(schema = "identity", name = "identity")
public class Identity extends TenantScopedEntity {

    public enum VerificationState { UNVERIFIED, EMAIL_VERIFIED, IDENTITY_PROOFED }

    @Enumerated(EnumType.STRING)
    @Column(name = "identity_type", nullable = false, updatable = false)
    private IdentityType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "lifecycle_status", nullable = false)
    private LifecycleStatus status;

    @Column(nullable = false)
    private String username;

    @Column(name = "external_subject")
    private String externalSubject;

    private boolean privileged;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_state", nullable = false)
    private VerificationState verificationState = VerificationState.UNVERIFIED;

    @Column(name = "mfa_enrolled")
    private boolean mfaEnrolled;

    @Column(name = "last_authenticated_at")
    private Instant lastAuthenticatedAt;

    @Column(name = "merged_into_id")
    private UUID mergedIntoId;

    @Column(name = "given_name")
    private String givenName;

    @Column(name = "family_name")
    private String familyName;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    private String email;
    private String phone;

    @Column(nullable = false)
    private String locale = "en";

    @Column(nullable = false)
    private String timezone = "UTC";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> attributes = new HashMap<>();

    @Column(name = "normalized_name")
    private String normalizedName;

    protected Identity() {
    }

    Identity(IdentityType type, String username, LifecycleStatus initialStatus) {
        this.type = type;
        this.username = username.trim().toLowerCase(java.util.Locale.ROOT);
        this.status = initialStatus;
    }

    void profile(String givenName, String familyName, String displayName, String email, String phone, String locale,
                 String timezone) {
        this.givenName = givenName;
        this.familyName = familyName;
        String fallback = ((givenName == null ? "" : givenName) + " " + (familyName == null ? "" : familyName)).trim();
        this.displayName = displayName != null && !displayName.isBlank() ? displayName
                : !fallback.isEmpty() ? fallback : username;
        this.email = Normalizer.email(email);
        this.phone = phone == null || phone.isBlank() ? null : Normalizer.phone(phone);
        if (locale != null && !locale.isBlank()) {
            this.locale = locale;
        }
        if (timezone != null && !timezone.isBlank()) {
            java.time.ZoneId.of(timezone); // validates
            this.timezone = timezone;
        }
        this.normalizedName = Normalizer.text(fallback.isEmpty() ? this.displayName : fallback);
    }

    LifecycleStatus transitionTo(LifecycleStatus target) {
        if (status == target) {
            throw ApiException.rule("status_unchanged", "Identity is already " + target);
        }
        if (!status.canTransitionTo(target)) {
            throw ApiException.rule("invalid_transition", "Cannot change identity status from " + status + " to "
                    + target);
        }
        LifecycleStatus previous = status;
        status = target;
        return previous;
    }

    void markMerged(UUID survivorId) {
        this.status = LifecycleStatus.MERGED;
        this.mergedIntoId = survivorId;
    }

    void anonymize() {
        String pseudonym = "erased-" + getId().toString().substring(0, 8);
        this.username = pseudonym + "-" + getId().toString().substring(24);
        this.givenName = null;
        this.familyName = null;
        this.displayName = "Erased identity";
        this.email = null;
        this.phone = null;
        this.normalizedName = null;
        this.attributes = new HashMap<>();
        // externalSubject is cleared by KeycloakAccountSync once the Keycloak account has been deleted.
    }

    public IdentitySummary toSummary() {
        return new IdentitySummary(getId(), getTenantId(), type, status, username, displayName, givenName, familyName,
                email, phone, locale, externalSubject, privileged, mfaEnrolled, lastAuthenticatedAt, getCreatedAt());
    }

    public IdentityType getType() { return type; }
    public LifecycleStatus getStatus() { return status; }
    public String getUsername() { return username; }
    public String getExternalSubject() { return externalSubject; }
    void setExternalSubject(String externalSubject) { this.externalSubject = externalSubject; }
    public boolean isPrivileged() { return privileged; }
    void setPrivileged(boolean privileged) { this.privileged = privileged; }
    public VerificationState getVerificationState() { return verificationState; }
    void setVerificationState(VerificationState v) { this.verificationState = v; }
    public boolean isMfaEnrolled() { return mfaEnrolled; }
    void setMfaEnrolled(boolean mfaEnrolled) { this.mfaEnrolled = mfaEnrolled; }
    public Instant getLastAuthenticatedAt() { return lastAuthenticatedAt; }
    void setLastAuthenticatedAt(Instant at) { this.lastAuthenticatedAt = at; }
    public UUID getMergedIntoId() { return mergedIntoId; }
    public String getGivenName() { return givenName; }
    public String getFamilyName() { return familyName; }
    public String getDisplayName() { return displayName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getLocale() { return locale; }
    public String getTimezone() { return timezone; }
    public Map<String, Object> getAttributes() { return attributes; }
    void setAttributes(Map<String, Object> attributes) { this.attributes = attributes == null ? new HashMap<>() : new HashMap<>(attributes); }
    public String getNormalizedName() { return normalizedName; }
}
