package tech.bprr.iam.federation.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.federation.internal.DirectoryConnection;
import tech.bprr.iam.federation.internal.FederationService;
import tech.bprr.iam.federation.internal.IdentityProviderConfig;

@RestController
class FederationController {

    record OidcRequest(@NotBlank String alias, @NotBlank @Size(max = 120) String displayName,
                       @NotBlank String issuer, @NotBlank String clientId, @NotBlank String clientSecret,
                       List<String> homeDomains, Map<String, String> claimMappings, String syncMode,
                       boolean trustEmail) {
    }

    record SamlRequest(@NotBlank String alias, @NotBlank @Size(max = 120) String displayName,
                       @NotBlank String metadataUrl, List<String> homeDomains, Map<String, String> attributeMappings,
                       String syncMode, boolean trustEmail) {
    }

    record IdpUpdate(@Size(max = 120) String displayName, Boolean enabled, List<String> homeDomains,
                     Map<String, String> mappings) {
    }

    record IdpResponse(UUID id, String alias, String protocol, String displayName, boolean enabled,
                       String discoveryUrl, String issuer, String clientId, List<String> homeDomains,
                       Map<String, String> mappings, String syncMode, boolean trustEmail) {
        static IdpResponse of(IdentityProviderConfig c) {
            return new IdpResponse(c.getId(), c.getAlias(), c.getProtocol().name(), c.getDisplayName(), c.isEnabled(),
                    c.getDiscoveryUrl(), c.getIssuer(), c.getClientId(), c.getHomeDomains(), c.getClaimMappings(),
                    c.getSyncMode(), c.isTrustEmail());
        }
    }

    record DirectoryRequest(@NotBlank String name, @NotNull DirectoryConnection.Vendor vendor,
                            @NotBlank String connectionUrl, @NotBlank String usersDn, String groupsDn,
                            @NotBlank String bindDn, @NotBlank String bindCredential,
                            @NotNull DirectoryConnection.EditMode editMode, Integer fullSyncPeriodSeconds,
                            Integer changedSyncPeriodSeconds) {
    }

    record DirectoryResponse(UUID id, String name, String vendor, String connectionUrl, String usersDn,
                             String groupsDn, String bindDn, String editMode, Instant lastSyncAt,
                             Map<String, Object> lastSyncResult) {
        static DirectoryResponse of(DirectoryConnection d) {
            return new DirectoryResponse(d.getId(), d.getName(), d.getVendor().name(), d.getConnectionUrl(),
                    d.getUsersDn(), d.getGroupsDn(), d.getBindDn(), d.getEditMode().name(), d.getLastSyncAt(),
                    d.getLastSyncResult());
        }
    }

    private final FederationService service;

    FederationController(FederationService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/federation/identity-providers")
    @PreAuthorize("hasAuthority('federation:manage')")
    List<IdpResponse> idps() {
        return service.listIdps().stream().map(IdpResponse::of).toList();
    }

    @PostMapping("/api/v1/federation/identity-providers/oidc")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('federation:manage')")
    IdpResponse addOidc(@Valid @RequestBody OidcRequest r) {
        return IdpResponse.of(service.addOidc(r.alias(), r.displayName(), r.issuer(), r.clientId(), r.clientSecret(),
                r.homeDomains(), r.claimMappings(), r.syncMode(), r.trustEmail()));
    }

    @PostMapping("/api/v1/federation/identity-providers/saml")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('federation:manage')")
    IdpResponse addSaml(@Valid @RequestBody SamlRequest r) {
        return IdpResponse.of(service.addSaml(r.alias(), r.displayName(), r.metadataUrl(), r.homeDomains(),
                r.attributeMappings(), r.syncMode(), r.trustEmail()));
    }

    @PatchMapping("/api/v1/federation/identity-providers/{id}")
    @PreAuthorize("hasAuthority('federation:manage')")
    IdpResponse update(@PathVariable UUID id, @Valid @RequestBody IdpUpdate r) {
        return IdpResponse.of(service.updateIdp(id, r.displayName(), r.enabled(), r.homeDomains(), r.mappings()));
    }

    @DeleteMapping("/api/v1/federation/identity-providers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('federation:manage')")
    void remove(@PathVariable UUID id) {
        service.removeIdp(id);
    }

    @GetMapping("/api/v1/federation/directories")
    @PreAuthorize("hasAuthority('federation:manage')")
    List<DirectoryResponse> directories() {
        return service.listDirectories().stream().map(DirectoryResponse::of).toList();
    }

    @PostMapping("/api/v1/federation/directories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('federation:manage')")
    DirectoryResponse addDirectory(@Valid @RequestBody DirectoryRequest r) {
        return DirectoryResponse.of(service.addDirectory(r.name(), r.vendor(), r.connectionUrl(), r.usersDn(),
                r.groupsDn(), r.bindDn(), r.bindCredential(), r.editMode(),
                r.fullSyncPeriodSeconds() == null ? 86400 : r.fullSyncPeriodSeconds(),
                r.changedSyncPeriodSeconds() == null ? 900 : r.changedSyncPeriodSeconds()));
    }

    @PostMapping("/api/v1/federation/directories/{id}/sync")
    @PreAuthorize("hasAuthority('federation:manage')")
    DirectoryResponse sync(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean full) {
        return DirectoryResponse.of(service.sync(id, full));
    }

    @DeleteMapping("/api/v1/federation/directories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('federation:manage')")
    void removeDirectory(@PathVariable UUID id) {
        service.removeDirectory(id);
    }

    /** Public: lets the login page route users to their organisation's IdP (kc_idp_hint). */
    @GetMapping("/api/v1/public/tenants/{slug}/idp-hint")
    Map<String, Object> hint(@PathVariable String slug, @RequestParam String email) {
        return service.idpHint(slug, email).<Map<String, Object>>map(a -> Map.of("idpHint", a)).orElse(Map.of());
    }
}
