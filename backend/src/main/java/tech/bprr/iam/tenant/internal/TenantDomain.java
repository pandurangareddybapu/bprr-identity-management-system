package tech.bprr.iam.tenant.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.AuditableEntity;

/** Tenant-owned DNS domain, proven by a TXT record at {@code _bprr-verification.<domain>}. */
@Entity
@Table(schema = "tenant", name = "tenant_domain")
public class TenantDomain extends AuditableEntity {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
    @Column(nullable = false, unique = true, updatable = false)
    private String domain;
    @Column(name = "verification_token", nullable = false)
    private String verificationToken;
    @Column(name = "verified_at")
    private Instant verifiedAt;

    protected TenantDomain() {
    }

    TenantDomain(UUID tenantId, String domain) {
        this.tenantId = tenantId;
        this.domain = domain;
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        this.verificationToken = "bprr-verify=" + HexFormat.of().formatHex(b);
    }

    void verified() { this.verifiedAt = Instant.now(); }

    public UUID getTenantId() { return tenantId; }
    public String getDomain() { return domain; }
    public String getVerificationToken() { return verificationToken; }
    public Instant getVerifiedAt() { return verifiedAt; }
}
