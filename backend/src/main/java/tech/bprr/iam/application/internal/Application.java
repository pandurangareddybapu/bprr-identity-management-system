package tech.bprr.iam.application.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tech.bprr.iam.application.ApplicationDirectory.ApplicationSummary;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "application", name = "application")
public class Application extends TenantScopedEntity {

    public enum Protocol { OIDC, SAML, SCIM_ONLY, LDAP, API }
    public enum Type { WEB, SPA, NATIVE, SERVICE, API }
    public enum Status { DRAFT, ACTIVE, DEPRECATED, DECOMMISSIONED }
    public enum RiskTier { LOW, MEDIUM, HIGH, CRITICAL }

    private static final Map<Status, Set<Status>> TRANSITIONS = Map.of(
            Status.DRAFT, EnumSet.of(Status.ACTIVE, Status.DECOMMISSIONED),
            Status.ACTIVE, EnumSet.of(Status.DEPRECATED, Status.DECOMMISSIONED),
            Status.DEPRECATED, EnumSet.of(Status.ACTIVE, Status.DECOMMISSIONED),
            Status.DECOMMISSIONED, EnumSet.noneOf(Status.class));

    @Column(nullable = false)
    private String name;
    private String description;
    @Column(name = "owner_identity_id", nullable = false)
    private UUID ownerIdentityId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Protocol protocol;
    @Enumerated(EnumType.STRING)
    @Column(name = "app_type", nullable = false)
    private Type appType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.DRAFT;
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_tier", nullable = false)
    private RiskTier riskTier = RiskTier.MEDIUM;
    @Column(name = "data_classification", nullable = false)
    private String dataClassification = "INTERNAL";
    @Column(name = "home_url")
    private String homeUrl;
    @Column(name = "decommissioned_at")
    private Instant decommissionedAt;

    protected Application() {
    }

    Application(String name, String description, UUID ownerIdentityId, Protocol protocol, Type appType) {
        this.name = name;
        this.description = description;
        this.ownerIdentityId = ownerIdentityId;
        this.protocol = protocol;
        this.appType = appType;
    }

    void update(String description, UUID ownerIdentityId, RiskTier riskTier, String dataClassification,
                String homeUrl) {
        requireNotDecommissioned();
        if (description != null) {
            this.description = description;
        }
        if (ownerIdentityId != null) {
            this.ownerIdentityId = ownerIdentityId;
        }
        if (riskTier != null) {
            this.riskTier = riskTier;
        }
        if (dataClassification != null) {
            this.dataClassification = dataClassification;
        }
        if (homeUrl != null) {
            this.homeUrl = homeUrl;
        }
    }

    Status transition(Status target) {
        if (!TRANSITIONS.get(status).contains(target)) {
            throw ApiException.rule("invalid_transition", "Cannot move application from " + status + " to " + target);
        }
        Status previous = status;
        status = target;
        if (target == Status.DECOMMISSIONED) {
            decommissionedAt = Instant.now();
        }
        return previous;
    }

    void requireNotDecommissioned() {
        if (status == Status.DECOMMISSIONED) {
            throw ApiException.rule("application_decommissioned", "Application is decommissioned");
        }
    }

    ApplicationSummary toSummary() {
        return new ApplicationSummary(getId(), name, ownerIdentityId, protocol.name(), status.name(), riskTier.name());
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public UUID getOwnerIdentityId() { return ownerIdentityId; }
    public Protocol getProtocol() { return protocol; }
    public Type getAppType() { return appType; }
    public Status getStatus() { return status; }
    public RiskTier getRiskTier() { return riskTier; }
    public String getDataClassification() { return dataClassification; }
    public String getHomeUrl() { return homeUrl; }
    public Instant getDecommissionedAt() { return decommissionedAt; }
}
