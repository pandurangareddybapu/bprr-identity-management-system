package tech.bprr.iam.application.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.application.internal.ApiResource;
import tech.bprr.iam.application.internal.ApiScope;
import tech.bprr.iam.application.internal.Application;
import tech.bprr.iam.application.internal.ApplicationClient;
import tech.bprr.iam.application.internal.ApplicationService;
import tech.bprr.iam.application.internal.ApplicationService.ClientCredentials;
import tech.bprr.iam.application.internal.Entitlement;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

/**
 * Application catalog and developer portal. Application owners can manage their own applications
 * ({@code @authz.ownsApplication}); administrators need {@code application:manage}.
 */
@RestController
@RequestMapping("/api/v1/applications")
class ApplicationController {

    record ApplicationResponse(UUID id, String name, String description, UUID ownerIdentityId, String protocol,
                               String appType, String status, String riskTier, String dataClassification,
                               String homeUrl, Instant createdAt, Instant decommissionedAt) {
        static ApplicationResponse of(Application a) {
            return new ApplicationResponse(a.getId(), a.getName(), a.getDescription(), a.getOwnerIdentityId(),
                    a.getProtocol().name(), a.getAppType().name(), a.getStatus().name(), a.getRiskTier().name(),
                    a.getDataClassification(), a.getHomeUrl(), a.getCreatedAt(), a.getDecommissionedAt());
        }
    }

    record RegisterRequest(@NotBlank @Size(max = 120) String name, @Size(max = 1000) String description,
                           @NotNull UUID ownerIdentityId, @NotNull Application.Protocol protocol,
                           @NotNull Application.Type appType) {
    }

    record UpdateRequest(@Size(max = 1000) String description, UUID ownerIdentityId, Application.RiskTier riskTier,
                         @Size(max = 40) String dataClassification, @Size(max = 2048) String homeUrl) {
    }

    record TransitionRequest(@NotNull Application.Status status, @NotBlank @Size(max = 500) String reason) {
    }

    record ClientRequest(@NotBlank String clientId, @NotNull ApplicationClient.ClientType clientType,
                         List<String> redirectUris, List<String> webOrigins, List<String> postLogoutRedirectUris) {
    }

    record ClientUrisRequest(@NotNull List<String> redirectUris, @NotNull List<String> webOrigins,
                             @NotNull List<String> postLogoutRedirectUris) {
    }

    record ClientResponse(UUID id, String clientId, String clientType, List<String> redirectUris,
                          List<String> webOrigins, List<String> postLogoutRedirectUris, boolean enabled,
                          UUID serviceIdentityId, Instant secretRotatedAt, List<UUID> grantedScopeIds) {
    }

    record ClientCreatedResponse(ClientResponse client, String clientSecret, String issuer, String note) {
    }

    record SecretResponse(String clientId, String clientSecret, String note) {
    }

    record ApiRequest(@NotBlank String audience, @Size(max = 500) String description) {
    }

    record ScopeRequest(@NotBlank String name, @Size(max = 500) String description) {
    }

    record ApiResponse(UUID id, String audience, String description, List<ScopeResponse> scopes) {
    }

    record ScopeResponse(UUID id, String name, String description) {
    }

    record EntitlementRequest(@NotBlank @Size(max = 255) String externalKey,
                              @NotBlank @Size(max = 200) String displayName,
                              @Size(max = 1000) String description, boolean privileged) {
    }

    record EntitlementUpdate(@Size(max = 200) String displayName, @Size(max = 1000) String description,
                             Boolean privileged) {
    }

    record EntitlementResponse(UUID id, String externalKey, String displayName, String description,
                               boolean privileged, boolean active) {
        static EntitlementResponse of(Entitlement e) {
            return new EntitlementResponse(e.getId(), e.getExternalKey(), e.getDisplayName(), e.getDescription(),
                    e.isPrivileged(), e.isActive());
        }
    }

    private static final String SECRET_NOTE = "Store this secret in your secrets manager now; it cannot be shown again.";

    private final ApplicationService service;

    ApplicationController(ApplicationService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('application:read') or #mine")
    PageResponse<ApplicationResponse> list(@RequestParam(required = false) String q,
                                           @RequestParam(defaultValue = "false") boolean mine,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "25") int size) {
        UUID owner = mine ? Actors.requireIdentity() : null;
        return PageResponse.of(service.list(q, owner, Pagination.of(page, size, Sort.by("name"))),
                ApplicationResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('application:manage')")
    ApplicationResponse register(@Valid @RequestBody RegisterRequest r) {
        return ApplicationResponse.of(service.register(r.name(), r.description(), r.ownerIdentityId(), r.protocol(),
                r.appType()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('application:read') or @authz.ownsApplication(#id)")
    ApplicationResponse get(@PathVariable UUID id) {
        return ApplicationResponse.of(service.get(id));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    ApplicationResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApplicationResponse.of(service.update(id, r.description(), r.ownerIdentityId(), r.riskTier(),
                r.dataClassification(), r.homeUrl()));
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('application:manage')")
    ApplicationResponse transition(@PathVariable UUID id, @Valid @RequestBody TransitionRequest r) {
        return ApplicationResponse.of(service.transition(id, r.status(), r.reason()));
    }

    // ---- clients

    @GetMapping("/{id}/clients")
    @PreAuthorize("hasAuthority('application:read') or @authz.ownsApplication(#id)")
    List<ClientResponse> clients(@PathVariable UUID id) {
        return service.clientsOf(id).stream().map(this::toResponse).toList();
    }

    @PostMapping("/{id}/clients")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('application:credentials') or @authz.ownsApplication(#id)")
    ClientCreatedResponse createClient(@PathVariable UUID id, @Valid @RequestBody ClientRequest r) {
        Map.Entry<ApplicationClient, ClientCredentials> created = service.createClient(id, r.clientId(),
                r.clientType(), r.redirectUris(), r.webOrigins(), r.postLogoutRedirectUris());
        String secret = created.getValue().clientSecret();
        return new ClientCreatedResponse(toResponse(created.getKey()), secret, service.issuer(),
                secret == null ? "Public client: use authorization code flow with PKCE (S256)." : SECRET_NOTE);
    }

    @PutMapping("/{id}/clients/{clientId}/uris")
    @PreAuthorize("hasAuthority('application:credentials') or @authz.ownsApplication(#id)")
    ClientResponse updateUris(@PathVariable UUID id, @PathVariable UUID clientId,
                              @Valid @RequestBody ClientUrisRequest r) {
        return toResponse(service.updateClientUris(id, clientId, r.redirectUris(), r.webOrigins(),
                r.postLogoutRedirectUris()));
    }

    @PostMapping("/{id}/clients/{clientId}/rotate-secret")
    @PreAuthorize("hasAuthority('application:credentials') or @authz.ownsApplication(#id)")
    SecretResponse rotate(@PathVariable UUID id, @PathVariable UUID clientId) {
        ClientCredentials c = service.rotateSecret(id, clientId);
        return new SecretResponse(c.clientId(), c.clientSecret(), SECRET_NOTE);
    }

    @PostMapping("/{id}/clients/{clientId}/enabled")
    @PreAuthorize("hasAuthority('application:credentials')")
    ClientResponse enable(@PathVariable UUID id, @PathVariable UUID clientId, @RequestParam boolean value) {
        return toResponse(service.setClientEnabled(id, clientId, value));
    }

    @PutMapping("/{id}/clients/{clientId}/scopes/{scopeId}")
    @PreAuthorize("hasAuthority('application:credentials')")
    void grantScope(@PathVariable UUID id, @PathVariable UUID clientId, @PathVariable UUID scopeId) {
        service.grantScope(id, clientId, scopeId);
    }

    @DeleteMapping("/{id}/clients/{clientId}/scopes/{scopeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('application:credentials')")
    void revokeScope(@PathVariable UUID id, @PathVariable UUID clientId, @PathVariable UUID scopeId) {
        service.revokeScope(id, clientId, scopeId);
    }

    // ---- APIs

    @GetMapping("/{id}/apis")
    @PreAuthorize("hasAuthority('application:read') or @authz.ownsApplication(#id)")
    List<ApiResponse> apis(@PathVariable UUID id) {
        List<ApiResource> resources = service.apiResourcesOf(id);
        List<ApiScope> scopes = service.scopesOf(resources.stream().map(ApiResource::getId).toList());
        return resources.stream().map(r -> new ApiResponse(r.getId(), r.getAudience(), r.getDescription(),
                scopes.stream().filter(s -> s.getApiResourceId().equals(r.getId()))
                        .map(s -> new ScopeResponse(s.getId(), s.getName(), s.getDescription())).toList())).toList();
    }

    @PostMapping("/{id}/apis")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    ApiResponse registerApi(@PathVariable UUID id, @Valid @RequestBody ApiRequest r) {
        ApiResource res = service.registerApi(id, r.audience(), r.description());
        return new ApiResponse(res.getId(), res.getAudience(), res.getDescription(), List.of());
    }

    @PostMapping("/{id}/apis/{apiId}/scopes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    ScopeResponse addScope(@PathVariable UUID id, @PathVariable UUID apiId, @Valid @RequestBody ScopeRequest r) {
        ApiScope s = service.addScope(id, apiId, r.name(), r.description());
        return new ScopeResponse(s.getId(), s.getName(), s.getDescription());
    }

    // ---- entitlements

    @GetMapping("/{id}/entitlements")
    @PreAuthorize("hasAuthority('application:read') or @authz.ownsApplication(#id)")
    List<EntitlementResponse> entitlements(@PathVariable UUID id) {
        service.get(id);
        return service.entitlementsOf(id).stream().map(e -> new EntitlementResponse(e.id(), e.externalKey(),
                e.displayName(), null, e.privileged(), e.active())).toList();
    }

    @PostMapping("/{id}/entitlements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    EntitlementResponse addEntitlement(@PathVariable UUID id, @Valid @RequestBody EntitlementRequest r) {
        return EntitlementResponse.of(service.addEntitlement(id, r.externalKey(), r.displayName(), r.description(),
                r.privileged()));
    }

    @PatchMapping("/{id}/entitlements/{entitlementId}")
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    EntitlementResponse updateEntitlement(@PathVariable UUID id, @PathVariable UUID entitlementId,
                                          @Valid @RequestBody EntitlementUpdate r) {
        return EntitlementResponse.of(service.updateEntitlement(id, entitlementId, r.displayName(), r.description(),
                r.privileged()));
    }

    @DeleteMapping("/{id}/entitlements/{entitlementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('application:manage') or @authz.ownsApplication(#id)")
    void deactivateEntitlement(@PathVariable UUID id, @PathVariable UUID entitlementId) {
        service.deactivateEntitlement(id, entitlementId);
    }

    private ClientResponse toResponse(ApplicationClient c) {
        return new ClientResponse(c.getId(), c.getExternalClientId(), c.getClientType().name(), c.getRedirectUris(),
                c.getWebOrigins(), c.getPostLogoutUris(), c.isEnabled(), c.getServiceIdentityId(),
                c.getSecretRotatedAt(), service.grantedScopes(c.getId()));
    }
}
