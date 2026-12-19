package tech.bprr.iam.provisioning.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** BPRR's record of an account it manages in a target system (last pushed state). */
@Entity
@Table(schema = "provisioning", name = "provisioned_account")
public class ProvisionedAccount extends TenantScopedEntity {

    public enum Status { ACTIVE, DISABLED, DELETED, MISSING }

    @Column(name = "connector_id", nullable = false)
    private UUID connectorId;
    @Column(name = "identity_id", nullable = false)
    private UUID identityId;
    @Column(name = "external_id", nullable = false)
    private String externalId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> groups = new ArrayList<>();
    @Column(name = "attributes_hash")
    private String attributesHash;
    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    protected ProvisionedAccount() {
    }

    ProvisionedAccount(UUID connectorId, UUID identityId, String externalId, Status status) {
        this.connectorId = connectorId;
        this.identityId = identityId;
        this.externalId = externalId;
        this.status = status;
    }

    void synced(Status status, List<String> groups, String attributesHash) {
        this.status = status;
        this.groups = new ArrayList<>(groups);
        this.attributesHash = attributesHash;
        this.lastSyncedAt = Instant.now();
    }

    void markMissing() { this.status = Status.MISSING; }
    void relink(String externalId) { this.externalId = externalId; }

    public UUID getConnectorId() { return connectorId; }
    public UUID getIdentityId() { return identityId; }
    public String getExternalId() { return externalId; }
    public Status getStatus() { return status; }
    public List<String> getGroups() { return groups; }
    public String getAttributesHash() { return attributesHash; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
}
