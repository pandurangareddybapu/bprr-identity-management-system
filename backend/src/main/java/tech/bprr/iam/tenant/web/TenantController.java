package tech.bprr.iam.tenant.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry.TenantPolicy;
import tech.bprr.iam.tenant.internal.Tenant;
import tech.bprr.iam.tenant.internal.TenantDomain;
import tech.bprr.iam.tenant.internal.TenantRegistryImpl;
import tech.bprr.iam.tenant.internal.TenantService;
import tech.bprr.iam.tenant.internal.TenantService.OnboardCommand;

@RestController
class TenantController {

    record TenantResponse(UUID id, String slug, String name, String realm, String status, String kind,
                          String primaryDomain, boolean selfRegistration, TenantPolicy policy,
                          Map<String, Object> branding, String provisioningError, String suspendedReason,
                          Instant createdAt) {
        static TenantResponse of(Tenant t) {
            return new TenantResponse(t.getId(), t.getSlug(), t.getName(), t.getRealm(), t.getStatus().name(),
                    t.getKind().name(), t.getPrimaryDomain(), t.isSelfRegistration(), t.getPolicy(), t.getBranding(),
                    t.getProvisioningError(), t.getSuspendedReason(), t.getCreatedAt());
        }
    }

    record OnboardRequest(@NotBlank String slug, @NotBlank @Size(max = 120) String name, @NotNull Tenant.Kind kind,
                          String primaryDomain, boolean selfRegistration, @NotBlank @Email String adminEmail,
                          @Size(max = 100) String adminGivenName, @Size(max = 100) String adminFamilyName,
                          TenantPolicy policy) {
    }

    record UpdateRequest(@Size(max = 120) String name, TenantPolicy policy, Map<String, Object> branding,
                         Boolean selfRegistration) {
    }

    record ReasonRequest(@NotBlank @Size(max = 500) String reason) {
    }

    record DomainRequest(@NotBlank String domain) {
    }

    record DomainResponse(UUID id, String domain, String txtRecordName, String txtRecordValue, Instant verifiedAt) {
        static DomainResponse of(TenantDomain d) {
            return new DomainResponse(d.getId(), d.getDomain(), "_bprr-verification." + d.getDomain(),
                    d.getVerificationToken(), d.getVerifiedAt());
        }
    }

    record LoginConfig(String tenantId, String slug, String name, String issuer, String clientId,
                       Map<String, Object> branding, boolean selfRegistration) {
    }

    private final TenantService service;
    private final TenantRegistryImpl registry;
    private final KeycloakProperties kc;

    TenantController(TenantService service, TenantRegistryImpl registry, KeycloakProperties kc) {
        this.service = service;
        this.registry = registry;
        this.kc = kc;
    }

    // ---- platform operator APIs

    @GetMapping("/api/v1/platform/tenants")
    @PreAuthorize("hasAuthority('platform:operator')")
    List<TenantResponse> list() {
        return service.list().stream().map(TenantResponse::of).toList();
    }

    @PostMapping("/api/v1/platform/tenants")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse onboard(@Valid @RequestBody OnboardRequest r) {
        return TenantResponse.of(service.onboard(new OnboardCommand(r.slug(), r.name(), r.kind(), r.primaryDomain(),
                r.selfRegistration(), r.adminEmail(), r.adminGivenName(), r.adminFamilyName(), r.policy())));
    }

    @GetMapping("/api/v1/platform/tenants/{id}")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse get(@PathVariable UUID id) {
        return TenantResponse.of(service.get(id));
    }

    @PostMapping("/api/v1/platform/tenants/{id}/retry")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse retry(@PathVariable UUID id) {
        return TenantResponse.of(service.retry(id));
    }

    @PostMapping("/api/v1/platform/tenants/{id}/suspend")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse suspend(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return TenantResponse.of(service.suspend(id, r.reason()));
    }

    @PostMapping("/api/v1/platform/tenants/{id}/reactivate")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse reactivate(@PathVariable UUID id) {
        return TenantResponse.of(service.reactivate(id));
    }

    @PostMapping("/api/v1/platform/tenants/{id}/decommission")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse decommission(@PathVariable UUID id) {
        return TenantResponse.of(service.decommission(id));
    }

    @PatchMapping("/api/v1/platform/tenants/{id}")
    @PreAuthorize("hasAuthority('platform:operator')")
    TenantResponse updateAsOperator(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return TenantResponse.of(service.update(id, r.name(), r.policy(), r.branding(), r.selfRegistration()));
    }

    // ---- tenant administrator APIs (own tenant only)

    @GetMapping("/api/v1/tenant")
    @PreAuthorize("hasAuthority('tenant:admin')")
    TenantResponse current() {
        return TenantResponse.of(service.get(TenantContext.require()));
    }

    @PatchMapping("/api/v1/tenant")
    @PreAuthorize("hasAuthority('tenant:admin')")
    TenantResponse updateOwn(@Valid @RequestBody UpdateRequest r) {
        if (r.policy() != null && r.policy().maxIdentities() != service.get(TenantContext.require()).getPolicy()
                .maxIdentities()) {
            throw ApiException.forbidden("Quotas are managed by the platform operator");
        }
        return TenantResponse.of(service.update(TenantContext.require(), r.name(), r.policy(), r.branding(),
                r.selfRegistration()));
    }

    @GetMapping("/api/v1/tenant/domains")
    @PreAuthorize("hasAuthority('tenant:admin')")
    List<DomainResponse> domains() {
        return service.domains(TenantContext.require()).stream().map(DomainResponse::of).toList();
    }

    @PostMapping("/api/v1/tenant/domains")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('tenant:admin')")
    DomainResponse addDomain(@Valid @RequestBody DomainRequest r) {
        return DomainResponse.of(service.addDomain(TenantContext.require(), r.domain()));
    }

    @PostMapping("/api/v1/tenant/domains/{domainId}/verify")
    @PreAuthorize("hasAuthority('tenant:admin')")
    DomainResponse verify(@PathVariable UUID domainId) {
        return DomainResponse.of(service.verifyDomain(TenantContext.require(), domainId));
    }

    // ---- public discovery for the login page

    @GetMapping("/api/v1/public/tenants/{slug}/login-config")
    LoginConfig loginConfig(@PathVariable String slug) {
        var info = registry.findBySlug(slug.toLowerCase()).filter(t -> t.active())
                .orElseThrow(() -> ApiException.notFound("Tenant", slug));
        Tenant t = service.get(info.id());
        return new LoginConfig(t.getId().toString(), t.getSlug(), t.getName(), kc.issuerFor(t.getRealm()),
                kc.portalClientId(), t.getBranding(), t.isSelfRegistration());
    }

    @GetMapping("/api/v1/public/platform/login-config")
    LoginConfig platformLoginConfig() {
        return new LoginConfig(null, "platform", "BPRR Platform", kc.issuerFor(kc.platformRealm()),
                kc.portalClientId(), Map.of(), false);
    }
}
