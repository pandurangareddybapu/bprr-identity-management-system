package tech.bprr.iam.tenant.internal;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationBootstrap;
import tech.bprr.iam.identity.AccountOperations;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.integration.keycloak.KeycloakSmtpProperties;
import tech.bprr.iam.integration.keycloak.RealmTemplate;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry.TenantPolicy;

/**
 * Tenant onboarding saga. Steps are idempotent, so a failed onboarding is safely retried: realm creation is
 * skipped if the realm exists, seeding is upsert-style and the admin identity is looked up before creation.
 */
@Service
public class TenantService {

    private static final Logger log = LoggerFactory.getLogger(TenantService.class);
    private static final java.util.regex.Pattern SLUG = java.util.regex.Pattern.compile("^[a-z][a-z0-9-]{2,39}$");
    private static final java.util.regex.Pattern DOMAIN = java.util.regex.Pattern.compile(
            "^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$");

    public record OnboardCommand(String slug, String name, Tenant.Kind kind, String primaryDomain,
                                 boolean selfRegistration, String adminEmail, String adminGivenName,
                                 String adminFamilyName, TenantPolicy policy) {
    }

    private final TenantRepository tenants;
    private final TenantDomainRepository domains;
    private final KeycloakAdminClient keycloak;
    private final KeycloakProperties kcProps;
    private final KeycloakSmtpProperties smtp;
    private final AuthorizationBootstrap authorization;
    private final IdentityDirectory identities;
    private final AccountOperations accounts;
    private final AuditLog audit;
    private final TenantRegistryImpl registry;
    private final TransactionTemplate tx;

    TenantService(TenantRepository tenants, TenantDomainRepository domains, KeycloakAdminClient keycloak,
                  KeycloakProperties kcProps, KeycloakSmtpProperties smtp, AuthorizationBootstrap authorization, IdentityDirectory identities,
                  AccountOperations accounts, AuditLog audit, TenantRegistryImpl registry,
                  PlatformTransactionManager tm) {
        this.tenants = tenants;
        this.domains = domains;
        this.keycloak = keycloak;
        this.kcProps = kcProps;
        this.smtp = smtp;
        this.authorization = authorization;
        this.identities = identities;
        this.accounts = accounts;
        this.audit = audit;
        this.registry = registry;
        this.tx = new TransactionTemplate(tm);
    }

    public List<Tenant> list() {
        return tx.execute(s -> tenants.findAll(org.springframework.data.domain.Sort.by("slug")));
    }

    public Tenant get(UUID id) {
        return tx.execute(s -> load(id));
    }

    public Tenant onboard(OnboardCommand c) {
        String slug = c.slug() == null ? "" : c.slug().trim().toLowerCase(Locale.ROOT);
        if (!SLUG.matcher(slug).matches()) {
            throw ApiException.badRequest("invalid_slug", "Slug must be 3-40 chars: lowercase letters, digits, -");
        }
        if (slug.equals("platform") || slug.equals("master") || slug.equals("admin")) {
            throw ApiException.badRequest("reserved_slug", "Slug is reserved");
        }
        if (c.primaryDomain() != null && !DOMAIN.matcher(c.primaryDomain().toLowerCase(Locale.ROOT)).matches()) {
            throw ApiException.badRequest("invalid_domain", "Invalid primary domain");
        }
        Tenant tenant = tx.execute(s -> {
            if (tenants.existsBySlug(slug)) {
                throw ApiException.conflict("tenant_exists", "Tenant slug already in use");
            }
            Tenant t = tenants.save(new Tenant(slug, c.name(), c.kind(), c.primaryDomain() == null ? null
                    : c.primaryDomain().toLowerCase(Locale.ROOT), c.selfRegistration(), c.adminEmail(),
                    c.adminGivenName(), c.adminFamilyName(), c.policy()));
            if (t.getPrimaryDomain() != null) {
                domains.save(new TenantDomain(t.getId(), t.getPrimaryDomain()));
            }
            audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.onboarding_started",
                    "tenant", t.getId()).detail("slug", slug).detail("kind", c.kind()).build());
            return t;
        });
        registry.evict();
        return provision(tenant.getId());
    }

    public Tenant retry(UUID tenantId) {
        tx.executeWithoutResult(s -> load(tenantId).retrying());
        return provision(tenantId);
    }

    private Tenant provision(UUID tenantId) {
        Tenant t = tx.execute(s -> load(tenantId));
        try {
            if (!keycloak.realmExists(t.getRealm())) {
                String portal = kcProps.portalBaseUrl() == null ? "https://localhost" : kcProps.portalBaseUrl();
                keycloak.createRealm(RealmTemplate.tenantRealm(t.getRealm(), t.getName(), t.getId(), kcProps,
                        t.isSelfRegistration(), List.of(portal + "/auth/callback", portal + "/auth/silent-renew", portal + "/"),
                        List.of(portal), smtp.toRealmConfig()));
            }
            TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(s -> {
                authorization.seedTenant();
                IdentitySummary admin = identities.findByIdentifier("EMAIL", t.getAdminEmail())
                        .orElseGet(() -> identities.create(new CreateIdentity(IdentityType.ADMINISTRATOR,
                                t.getAdminEmail().toLowerCase(Locale.ROOT), t.getAdminGivenName(),
                                t.getAdminFamilyName(), null, t.getAdminEmail(), null, null, null,
                                LifecycleStatus.ACTIVE, Map.of("source", "tenant-onboarding"), Map.of())));
                authorization.grantTenantAdministrator(admin.id());
                accounts.invite(admin.id());
            }));
            Tenant done = tx.execute(s -> {
                Tenant x = load(tenantId);
                x.provisioned();
                audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.provisioned",
                        "tenant", tenantId).detail("realm", x.getRealm()).build());
                return x;
            });
            registry.evict();
            return done;
        } catch (RuntimeException e) {
            log.error("Provisioning of tenant {} failed", tenantId, e);
            String msg = e instanceof ApiException api ? api.getMessage() : "Unexpected provisioning error";
            tx.executeWithoutResult(s -> {
                load(tenantId).provisioningFailed(msg);
                audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.provisioning_failed",
                        "tenant", tenantId).outcome(AuditEntry.Outcome.FAILURE).reason(msg).build());
            });
            registry.evict();
            throw e instanceof ApiException api ? api : ApiException.upstream("provisioning", msg);
        }
    }

    public Tenant suspend(UUID tenantId, String reason) {
        Tenant t = tx.execute(s -> {
            Tenant x = load(tenantId);
            x.suspend(reason);
            audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.suspended", "tenant",
                    tenantId).reason(reason).build());
            return x;
        });
        keycloak.updateRealm(t.getRealm(), Map.of("enabled", false));
        registry.evict();
        return t;
    }

    public Tenant reactivate(UUID tenantId) {
        Tenant t = tx.execute(s -> {
            Tenant x = load(tenantId);
            x.reactivate();
            audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.reactivated", "tenant",
                    tenantId).build());
            return x;
        });
        keycloak.updateRealm(t.getRealm(), Map.of("enabled", true));
        registry.evict();
        return t;
    }

    public Tenant decommission(UUID tenantId) {
        Tenant t = tx.execute(s -> {
            Tenant x = load(tenantId);
            x.decommission();
            audit.record(tech.bprr.iam.audit.AuditLog.PLATFORM_TENANT, AuditEntry.of("tenant.decommissioned",
                    "tenant", tenantId).build());
            return x;
        });
        registry.evict();
        return t;
    }

    public Tenant update(UUID tenantId, String name, TenantPolicy policy, Map<String, Object> branding,
                         Boolean selfRegistration) {
        if (policy != null) {
            validatePolicy(policy);
        }
        Tenant t = tx.execute(s -> {
            Tenant x = load(tenantId);
            TenantPolicy before = x.getPolicy();
            x.update(name, policy, branding, selfRegistration);
            audit.record(tenantId, AuditEntry.of("tenant.settings_updated", "tenant", tenantId)
                    .change("policy", before, x.getPolicy()).detail("selfRegistration", selfRegistration).build());
            return x;
        });
        if (selfRegistration != null || name != null) {
            keycloak.updateRealm(t.getRealm(), Map.of("registrationAllowed", t.isSelfRegistration(),
                    "displayName", t.getName()));
        }
        registry.evict();
        return t;
    }

    static void validatePolicy(TenantPolicy p) {
        if (p.auditRetentionDays() < 365 || p.auditRetentionDays() > 3650) {
            throw ApiException.badRequest("invalid_policy", "Audit retention must be 365-3650 days");
        }
        if (p.dormantAfterDays() < 7 || p.maxConcurrentSessions() < 1 || p.maxIdentities() < 1
                || p.breakGlassMaxMinutes() < 15 || p.breakGlassMaxMinutes() > 1440) {
            throw ApiException.badRequest("invalid_policy", "Policy values are out of range");
        }
    }

    // ---------------------------------------------------------------- domains

    public List<TenantDomain> domains(UUID tenantId) {
        return tx.execute(s -> domains.findByTenantId(tenantId));
    }

    public TenantDomain addDomain(UUID tenantId, String domain) {
        String d = domain.trim().toLowerCase(Locale.ROOT);
        if (!DOMAIN.matcher(d).matches()) {
            throw ApiException.badRequest("invalid_domain", "Invalid domain name");
        }
        return tx.execute(s -> {
            load(tenantId);
            if (domains.findByDomain(d).isPresent()) {
                throw ApiException.conflict("domain_claimed", "Domain is already registered");
            }
            TenantDomain td = domains.save(new TenantDomain(tenantId, d));
            audit.record(tenantId, AuditEntry.of("tenant.domain_added", "tenant_domain", td.getId())
                    .detail("domain", d).build());
            return td;
        });
    }

    /** Verifies domain ownership through a DNS TXT lookup. */
    public TenantDomain verifyDomain(UUID tenantId, UUID domainId) {
        TenantDomain td = tx.execute(s -> domains.findById(domainId).filter(x -> x.getTenantId().equals(tenantId))
                .orElseThrow(() -> ApiException.notFound("Domain", domainId)));
        List<String> records = txtRecords("_bprr-verification." + td.getDomain());
        if (!records.contains(td.getVerificationToken())) {
            throw ApiException.rule("verification_failed", "TXT record _bprr-verification." + td.getDomain()
                    + " does not contain the expected token");
        }
        return tx.execute(s -> {
            TenantDomain x = domains.findById(domainId).orElseThrow();
            x.verified();
            audit.record(tenantId, AuditEntry.of("tenant.domain_verified", "tenant_domain", domainId)
                    .detail("domain", x.getDomain()).build());
            return x;
        });
    }

    static List<String> txtRecords(String name) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        env.put("com.sun.jndi.dns.timeout.initial", "2000");
        env.put("com.sun.jndi.dns.timeout.retries", "2");
        List<String> out = new ArrayList<>();
        try {
            InitialDirContext ctx = new InitialDirContext(env);
            Attribute attr = ctx.getAttributes(name, new String[]{"TXT"}).get("TXT");
            if (attr != null) {
                for (int i = 0; i < attr.size(); i++) {
                    out.add(attr.get(i).toString().replace("\"", "").trim());
                }
            }
            ctx.close();
        } catch (NamingException e) {
            log.info("TXT lookup for {} failed: {}", name, e.getMessage());
        }
        return out;
    }

    private Tenant load(UUID id) {
        return tenants.findById(id).orElseThrow(() -> ApiException.notFound("Tenant", id));
    }
}
