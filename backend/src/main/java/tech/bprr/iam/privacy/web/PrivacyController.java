package tech.bprr.iam.privacy.web;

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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.privacy.internal.ConsentPurpose;
import tech.bprr.iam.privacy.internal.DataSubjectRequest;
import tech.bprr.iam.privacy.internal.PrivacyService;
import tech.bprr.iam.privacy.internal.PrivacyService.ConsentState;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1")
class PrivacyController {

    record PurposeRequest(@NotBlank String key, @NotBlank @Size(max = 200) String title,
                          @NotBlank @Size(max = 4000) String description, @NotBlank String legalBasis,
                          boolean required) {
    }

    record PurposeResponse(UUID id, String key, int version, String title, String description, String legalBasis,
                           boolean required) {
        static PurposeResponse of(ConsentPurpose p) {
            return new PurposeResponse(p.getId(), p.getKey(), p.getPurposeVersion(), p.getTitle(), p.getDescription(),
                    p.getLegalBasis(), p.isRequired());
        }
    }

    record ConsentRequest(@NotNull Boolean granted) {
    }

    record DsrRequest(@NotNull DataSubjectRequest.Type type, @Size(max = 4000) String details, UUID identityId) {
    }

    record ResolveRequest(boolean completed, @NotBlank @Size(max = 2000) String note) {
    }

    record DsrResponse(UUID id, UUID identityId, String type, String status, String details, Instant dueAt,
                       UUID approvalProcessId, Map<String, Object> exportData, Instant createdAt,
                       Instant completedAt, String rejectionReason) {
        static DsrResponse of(DataSubjectRequest r) {
            return new DsrResponse(r.getId(), r.getIdentityId(), r.getType().name(), r.getStatus().name(),
                    r.getDetails(), r.getDueAt(), r.getApprovalProcessId(), r.getExportData(), r.getCreatedAt(),
                    r.getCompletedAt(), r.getRejectionReason());
        }
    }

    private final PrivacyService service;

    PrivacyController(PrivacyService service) {
        this.service = service;
    }

    @GetMapping("/privacy/purposes")
    List<PurposeResponse> purposes() {
        return service.activePurposes().stream().map(PurposeResponse::of).toList();
    }

    @PostMapping("/privacy/purposes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('privacy:manage')")
    PurposeResponse publish(@Valid @RequestBody PurposeRequest r) {
        return PurposeResponse.of(service.publishPurpose(r.key(), r.title(), r.description(), r.legalBasis(),
                r.required()));
    }

    @GetMapping("/me/consents")
    List<ConsentState> myConsents() {
        return service.consentsOf(Actors.requireIdentity());
    }

    @PutMapping("/me/consents/{purposeKey}")
    List<ConsentState> setConsent(@PathVariable String purposeKey, @Valid @RequestBody ConsentRequest r) {
        service.recordConsent(Actors.requireIdentity(), purposeKey, r.granted(), "self-service");
        return service.consentsOf(Actors.requireIdentity());
    }

    @GetMapping("/identities/{id}/consents")
    @PreAuthorize("hasAuthority('privacy:manage')")
    List<ConsentState> consents(@PathVariable UUID id) {
        return service.consentsOf(id);
    }

    @PostMapping("/privacy/requests")
    @ResponseStatus(HttpStatus.CREATED)
    DsrResponse submit(@Valid @RequestBody DsrRequest r) {
        UUID subject = r.identityId() == null ? Actors.requireIdentity() : r.identityId();
        return DsrResponse.of(service.submit(subject, r.type(), r.details()));
    }

    @GetMapping("/me/privacy-requests")
    List<DsrResponse> mine() {
        return service.requestsOf(Actors.requireIdentity()).stream().map(DsrResponse::of).toList();
    }

    @GetMapping("/privacy/requests/{id}")
    DsrResponse get(@PathVariable UUID id) {
        return DsrResponse.of(service.get(id));
    }

    @GetMapping("/privacy/requests")
    @PreAuthorize("hasAuthority('privacy:manage')")
    PageResponse<DsrResponse> all(@RequestParam(required = false) DataSubjectRequest.Status status,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(service.all(status, Pagination.of(page, size, Sort.by("dueAt"))), DsrResponse::of);
    }

    @PostMapping("/privacy/requests/{id}/resolve")
    @PreAuthorize("hasAuthority('privacy:manage')")
    DsrResponse resolve(@PathVariable UUID id, @Valid @RequestBody ResolveRequest r) {
        return DsrResponse.of(service.resolve(id, r.completed(), r.note()));
    }
}
