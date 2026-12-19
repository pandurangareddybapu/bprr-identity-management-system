package tech.bprr.iam.tenant.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.HashMap;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.AuditableEntity;
import tech.bprr.iam.shared.tenant.TenantRegistry.TenantPolicy;

/** Tenant record. Not tenant-scoped itself; only platform operators manage it. */
@Entity
@Table(schema = "tenant", name = "tenant")
public class Tenant extends AuditableEntity {

    public enum Status { PROVISIONING, PROVISIONING_FAILED, ACTIVE, SUSPENDED, DECOMMISSIONED }
    public enum Kind { WORKFORCE, CUSTOMER, PARTNER, MIXED }

    @Column(nullable = false, unique = true, updatable = false)
    private String slug;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false, unique = true, updatable = false)
    private String realm;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PROVISIONING;
    @Enumerated(EnumType.STRING)
    @Column(name = "tenant_kind", nullable = false)
    private Kind kind;
    @Column(name = "primary_domain")
    private String primaryDomain;
    @Column(name = "self_registration")
    private boolean selfRegistration;
    @Column(name = "default_identity_type", nullable = false)
    private String defaultIdentityType = "CUSTOMER";
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private TenantPolicy policy = TenantPolicy.defaults();
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> branding = new HashMap<>();
    @Column(name = "admin_email", nullable = false)
    private String adminEmail;
    @Column(name = "admin_given_name")
    private String adminGivenName;
    @Column(name = "admin_family_name")
    private String adminFamilyName;
    @Column(name = "provisioning_error")
    private String provisioningError;
    @Column(name = "suspended_reason")
    private String suspendedReason;

    protected Tenant() {
    }

    Tenant(String slug, String name, Kind kind, String primaryDomain, boolean selfRegistration, String adminEmail,
           String adminGivenName, String adminFamilyName, TenantPolicy policy) {
        this.slug = slug;
        this.name = name;
        this.realm = "t-" + slug;
        this.kind = kind;
        this.primaryDomain = primaryDomain;
        this.selfRegistration = selfRegistration;
        this.adminEmail = adminEmail;
        this.adminGivenName = adminGivenName;
        this.adminFamilyName = adminFamilyName;
        this.defaultIdentityType = kind == Kind.WORKFORCE ? "EMPLOYEE" : kind == Kind.PARTNER ? "PARTNER" : "CUSTOMER";
        if (policy != null) {
            this.policy = policy;
        }
    }

    void provisioned() {
        status = Status.ACTIVE;
        provisioningError = null;
    }

    void provisioningFailed(String error) {
        status = Status.PROVISIONING_FAILED;
        provisioningError = error;
    }

    void retrying() {
        if (status != Status.PROVISIONING_FAILED && status != Status.PROVISIONING) {
            throw ApiException.rule("invalid_state", "Only failed provisioning can be retried");
        }
        status = Status.PROVISIONING;
    }

    void suspend(String reason) {
        if (status != Status.ACTIVE) {
            throw ApiException.rule("invalid_state", "Only active tenants can be suspended");
        }
        status = Status.SUSPENDED;
        suspendedReason = reason;
    }

    void reactivate() {
        if (status != Status.SUSPENDED) {
            throw ApiException.rule("invalid_state", "Only suspended tenants can be reactivated");
        }
        status = Status.ACTIVE;
        suspendedReason = null;
    }

    void decommission() {
        if (status != Status.SUSPENDED) {
            throw ApiException.rule("invalid_state", "Suspend the tenant before decommissioning");
        }
        status = Status.DECOMMISSIONED;
    }

    void update(String name, TenantPolicy policy, Map<String, Object> branding, Boolean selfRegistration) {
        if (name != null) {
            this.name = name;
        }
        if (policy != null) {
            this.policy = policy;
        }
        if (branding != null) {
            this.branding = new HashMap<>(branding);
        }
        if (selfRegistration != null) {
            this.selfRegistration = selfRegistration;
        }
    }

    public String getSlug() { return slug; }
    public String getName() { return name; }
    public String getRealm() { return realm; }
    public Status getStatus() { return status; }
    public Kind getKind() { return kind; }
    public String getPrimaryDomain() { return primaryDomain; }
    public boolean isSelfRegistration() { return selfRegistration; }
    public String getDefaultIdentityType() { return defaultIdentityType; }
    public TenantPolicy getPolicy() { return policy; }
    public Map<String, Object> getBranding() { return branding; }
    public String getAdminEmail() { return adminEmail; }
    public String getAdminGivenName() { return adminGivenName; }
    public String getAdminFamilyName() { return adminFamilyName; }
    public String getProvisioningError() { return provisioningError; }
    public String getSuspendedReason() { return suspendedReason; }
}
