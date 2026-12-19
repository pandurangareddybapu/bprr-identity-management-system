package tech.bprr.iam.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.Normalizer;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** A unique identifier (email, phone, employee number...) bound to exactly one identity per tenant. */
@Entity
@Table(schema = "identity", name = "identity_identifier")
public class IdentityIdentifier extends TenantScopedEntity {

    public static final Set<String> TYPES = Set.of("EMAIL", "PHONE", "USERNAME", "EMPLOYEE_NUMBER", "EXTERNAL_ID",
            "CUSTOMER_REFERENCE", "PARTNER_REFERENCE", "NATIONAL_ID_HASH");

    @Column(name = "identity_id", nullable = false)
    private UUID identityId;

    @Column(name = "identifier_type", nullable = false, updatable = false)
    private String type;

    @Column(nullable = false)
    private String value;

    @Column(name = "normalized_value", nullable = false)
    private String normalizedValue;

    @Column(name = "is_primary")
    private boolean primary;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    protected IdentityIdentifier() {
    }

    IdentityIdentifier(UUID identityId, String type, String value, boolean primary) {
        if (!TYPES.contains(type)) {
            throw ApiException.badRequest("invalid_identifier_type", "Unsupported identifier type " + type);
        }
        if (value == null || value.isBlank() || value.length() > 320) {
            throw ApiException.badRequest("invalid_identifier", "Identifier value is required (max 320 chars)");
        }
        if (type.equals("EMAIL") && !value.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw ApiException.badRequest("invalid_identifier", "Invalid email address");
        }
        this.identityId = identityId;
        this.type = type;
        this.value = value.trim();
        this.normalizedValue = Normalizer.identifier(type, value);
        this.primary = primary;
    }

    void reassignTo(UUID survivorId) {
        this.identityId = survivorId;
        this.primary = false;
    }

    void verify() {
        this.verifiedAt = Instant.now();
    }

    public UUID getIdentityId() { return identityId; }
    public String getType() { return type; }
    public String getValue() { return value; }
    public String getNormalizedValue() { return normalizedValue; }
    public boolean isPrimary() { return primary; }
    public Instant getVerifiedAt() { return verifiedAt; }
}
