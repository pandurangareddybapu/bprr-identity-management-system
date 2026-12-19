package tech.bprr.iam.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Directed relationship: {@code from} has {@code type} {@code to} (e.g. from=employee MANAGER to=manager). */
@Entity
@Table(schema = "identity", name = "identity_relationship")
public class IdentityRelationship extends TenantScopedEntity {

    public enum Type { MANAGER, SPONSOR, DELEGATE, OWNER, GUARDIAN }

    @Column(name = "from_identity_id", nullable = false)
    private UUID fromIdentityId;

    @Column(name = "to_identity_id", nullable = false)
    private UUID toIdentityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "relationship_type", nullable = false)
    private Type type;

    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;

    @Column(name = "valid_until")
    private Instant validUntil;

    protected IdentityRelationship() {
    }

    IdentityRelationship(UUID from, UUID to, Type type, Instant validFrom, Instant validUntil) {
        this.fromIdentityId = from;
        this.toIdentityId = to;
        this.type = type;
        this.validFrom = validFrom == null ? Instant.now() : validFrom;
        this.validUntil = validUntil;
    }

    boolean activeAt(Instant at) {
        return !validFrom.isAfter(at) && (validUntil == null || validUntil.isAfter(at));
    }

    void end(Instant at) {
        this.validUntil = at.isBefore(validFrom) ? validFrom.plusMillis(1) : at;
    }

    void repoint(UUID oldId, UUID newId) {
        if (fromIdentityId.equals(oldId)) {
            fromIdentityId = newId;
        }
        if (toIdentityId.equals(oldId)) {
            toIdentityId = newId;
        }
    }

    public UUID getFromIdentityId() { return fromIdentityId; }
    public UUID getToIdentityId() { return toIdentityId; }
    public Type getType() { return type; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidUntil() { return validUntil; }
}
