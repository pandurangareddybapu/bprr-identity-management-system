package tech.bprr.iam.accessrequest.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.accessrequest.internal.AccessRequest;
import tech.bprr.iam.accessrequest.internal.AccessRequestItem;
import tech.bprr.iam.accessrequest.internal.AccessRequestService;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/access-requests")
class AccessRequestController {

    record SubmitRequest(UUID subjectIdentityId, @NotEmpty @Size(max = 10) List<UUID> roleIds,
                         @NotBlank @Size(min = 10, max = 2000) String justification, Integer durationDays) {
    }

    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    record ItemResponse(UUID roleId, String roleName, String status, UUID assignmentId, String failureReason) {
    }

    record RequestResponse(UUID id, UUID requesterId, UUID subjectIdentityId, String status, String justification,
                           Integer durationDays, UUID approvalProcessId, List<Map<String, Object>> sodFindings,
                           UUID resubmittedFrom, Instant createdAt, Instant decidedAt, Instant fulfilledAt,
                           String outcomeComment, List<ItemResponse> items) {
    }

    private final AccessRequestService service;

    AccessRequestController(AccessRequestService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RequestResponse submit(@Valid @RequestBody SubmitRequest r) {
        return toResponse(service.submit(r.subjectIdentityId(), r.roleIds(), r.justification(), r.durationDays(),
                null));
    }

    @GetMapping("/mine")
    PageResponse<RequestResponse> mine(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(service.mine(Pagination.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))),
                this::toResponse);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('access-request:admin')")
    PageResponse<RequestResponse> all(@RequestParam(required = false) AccessRequest.Status status,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(service.all(status, Pagination.of(page, size, Sort.by(Sort.Direction.DESC,
                "createdAt"))), this::toResponse);
    }

    @GetMapping("/{id}")
    RequestResponse get(@PathVariable UUID id) {
        return toResponse(service.get(id));
    }

    @PostMapping("/{id}/cancel")
    RequestResponse cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return toResponse(service.cancel(id, r.reason()));
    }

    @PostMapping("/{id}/resubmit")
    @ResponseStatus(HttpStatus.CREATED)
    RequestResponse resubmit(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return toResponse(service.resubmit(id, r.reason()));
    }

    private RequestResponse toResponse(AccessRequest r) {
        List<ItemResponse> items = service.itemsOf(r.getId()).stream().map((AccessRequestItem i) ->
                new ItemResponse(i.getRoleId(), i.getRoleName(), i.getStatus().name(), i.getAssignmentId(),
                        i.getFailureReason())).toList();
        return new RequestResponse(r.getId(), r.getRequesterId(), r.getSubjectIdentityId(), r.getStatus().name(),
                r.getJustification(), r.getRequestedDays(), r.getApprovalProcessId(), r.getSodFindings(),
                r.getResubmittedFrom(), r.getCreatedAt(), r.getDecidedAt(), r.getFulfilledAt(),
                r.getOutcomeComment(), items);
    }
}
