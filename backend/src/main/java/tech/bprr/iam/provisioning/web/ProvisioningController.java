package tech.bprr.iam.provisioning.web;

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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.provisioning.internal.Connector;
import tech.bprr.iam.provisioning.internal.ProvisionedAccount;
import tech.bprr.iam.provisioning.internal.ProvisioningJob;
import tech.bprr.iam.provisioning.internal.ProvisioningService;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/provisioning")
@PreAuthorize("hasAuthority('provisioning:manage')")
class ProvisioningController {

    record ConnectorRequest(@NotNull UUID applicationId, @NotBlank @Size(max = 120) String name,
                            @NotNull Connector.Type type, @NotBlank @Size(max = 2048) String baseUrl,
                            @NotNull Connector.AuthType authType, Map<String, String> credentials,
                            Map<String, Object> settings, Map<String, String> attributeMappings,
                            Connector.DeprovisionAction deprovisionAction) {
    }

    record ConnectorUpdate(@Size(max = 2048) String baseUrl, Map<String, String> credentials,
                           Map<String, Object> settings, Map<String, String> attributeMappings,
                           Connector.DeprovisionAction deprovisionAction) {
    }

    /** Never includes credentials; only whether they are configured. */
    record ConnectorResponse(UUID id, UUID applicationId, String name, String type, String baseUrl, String authType,
                             boolean credentialsConfigured, Map<String, Object> settings,
                             Map<String, String> attributeMappings, String deprovisionAction, boolean enabled,
                             Instant lastReconciledAt) {
        static ConnectorResponse of(Connector c) {
            return new ConnectorResponse(c.getId(), c.getApplicationId(), c.getName(), c.getType().name(),
                    c.getBaseUrl(), c.getAuthType().name(), c.getEncryptedCredentials() != null, c.getSettings(),
                    c.getAttributeMappings(), c.getDeprovisionAction().name(), c.isEnabled(), c.getLastReconciledAt());
        }
    }

    record JobResponse(UUID id, UUID connectorId, UUID identityId, String operation, String status, int attempts,
                       Instant nextAttemptAt, String lastError, Map<String, Object> result, String correlationId,
                       String triggerReason, Instant createdAt, Instant completedAt) {
        static JobResponse of(ProvisioningJob j) {
            return new JobResponse(j.getId(), j.getConnectorId(), j.getIdentityId(), j.getOperation().name(),
                    j.getStatus().name(), j.getAttempts(), j.getNextAttemptAt(), j.getLastError(), j.getResult(),
                    j.getCorrelationId(), j.getTriggerReason(), j.getCreatedAt(), j.getCompletedAt());
        }
    }

    record AccountResponse(UUID id, UUID connectorId, String externalId, String status, List<String> groups,
                           Instant lastSyncedAt) {
        static AccountResponse of(ProvisionedAccount a) {
            return new AccountResponse(a.getId(), a.getConnectorId(), a.getExternalId(), a.getStatus().name(),
                    a.getGroups(), a.getLastSyncedAt());
        }
    }

    private final ProvisioningService service;

    ProvisioningController(ProvisioningService service) {
        this.service = service;
    }

    @GetMapping("/connectors")
    List<ConnectorResponse> connectors() {
        return service.list().stream().map(ConnectorResponse::of).toList();
    }

    @PostMapping("/connectors")
    @ResponseStatus(HttpStatus.CREATED)
    ConnectorResponse create(@Valid @RequestBody ConnectorRequest r) {
        return ConnectorResponse.of(service.create(r.applicationId(), r.name(), r.type(), r.baseUrl(), r.authType(),
                r.credentials(), r.settings(), r.attributeMappings(), r.deprovisionAction()));
    }

    @GetMapping("/connectors/{id}")
    ConnectorResponse get(@PathVariable UUID id) {
        return ConnectorResponse.of(service.get(id));
    }

    @PatchMapping("/connectors/{id}")
    ConnectorResponse update(@PathVariable UUID id, @Valid @RequestBody ConnectorUpdate r) {
        return ConnectorResponse.of(service.update(id, r.baseUrl(), r.credentials(), r.settings(),
                r.attributeMappings(), r.deprovisionAction()));
    }

    @PostMapping("/connectors/{id}/enabled")
    ConnectorResponse enable(@PathVariable UUID id, @RequestParam boolean value) {
        return ConnectorResponse.of(service.setEnabled(id, value));
    }

    @PostMapping("/connectors/{id}/test")
    Map<String, Object> test(@PathVariable UUID id) {
        return service.test(id);
    }

    @PostMapping("/connectors/{id}/reconcile")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, Object> reconcile(@PathVariable UUID id) {
        return Map.of("queued", service.requestReconcile(id));
    }

    @GetMapping("/jobs")
    PageResponse<JobResponse> jobs(@RequestParam(required = false) ProvisioningJob.Status status,
                                   @RequestParam(required = false) UUID identityId,
                                   @RequestParam(required = false) UUID connectorId,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(service.jobs(status, identityId, connectorId, Pagination.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt"))), JobResponse::of);
    }

    @PostMapping("/jobs/{id}/retry")
    void retry(@PathVariable UUID id) {
        service.retry(id);
    }

    @PostMapping("/jobs/{id}/cancel")
    void cancel(@PathVariable UUID id) {
        service.cancel(id);
    }

    @GetMapping("/identities/{identityId}/accounts")
    List<AccountResponse> accounts(@PathVariable UUID identityId) {
        return service.accountsOf(identityId).stream().map(AccountResponse::of).toList();
    }
}
