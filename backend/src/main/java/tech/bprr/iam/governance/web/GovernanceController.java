package tech.bprr.iam.governance.web;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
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
import tech.bprr.iam.governance.internal.AccessReview;
import tech.bprr.iam.governance.internal.AccessReviewItem;
import tech.bprr.iam.governance.internal.Finding;
import tech.bprr.iam.governance.internal.GovernanceService;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/governance")
class GovernanceController {

    record CampaignRequest(@NotBlank @Size(max = 200) String name, @Size(max = 2000) String description,
                           @NotNull AccessReview.Scope scope, UUID scopeRef,
                           @NotNull AccessReview.ReviewerStrategy reviewerStrategy, UUID specificReviewerId,
                           @NotNull UUID fallbackReviewerId, @NotNull Instant dueAt, boolean autoRevoke,
                           Integer recurrenceMonths) {
    }

    record CampaignResponse(UUID id, String name, String description, String scope, UUID scopeRef,
                            String reviewerStrategy, Instant dueAt, String status, boolean autoRevoke,
                            Integer recurrenceMonths, Instant launchedAt, Instant completedAt,
                            Map<String, Long> progress) {
    }

    record ItemResponse(UUID id, UUID reviewId, UUID assignmentId, UUID identityId, UUID roleId, String roleName,
                        boolean privileged, UUID reviewerId, String decision, String comment, Instant decidedAt) {
        static ItemResponse of(AccessReviewItem i) {
            return new ItemResponse(i.getId(), i.getReviewId(), i.getAssignmentId(), i.getIdentityId(),
                    i.getRoleId(), i.getRoleName(), i.isPrivileged(), i.getReviewerId(), i.getDecision().name(),
                    i.getComment(), i.getDecidedAt());
        }
    }

    record DecisionRequest(@NotNull AccessReviewItem.Decision decision, @Size(max = 2000) String comment) {
    }

    record ResolveRequest(@NotNull Finding.Status status, @NotBlank @Size(max = 2000) String resolution) {
    }

    record FindingResponse(UUID id, String type, UUID identityId, String reference, String severity,
                           String summary, Map<String, Object> details, String status, String resolution,
                           Instant createdAt, Instant lastSeenAt, Instant resolvedAt) {
        static FindingResponse of(Finding f) {
            return new FindingResponse(f.getId(), f.getType().name(), f.getIdentityId(), f.getReference(),
                    f.getSeverity(), f.getSummary(), f.getDetails(), f.getStatus().name(), f.getResolution(),
                    f.getCreatedAt(), f.getLastSeenAt(), f.getResolvedAt());
        }
    }

    private final GovernanceService service;

    GovernanceController(GovernanceService service) {
        this.service = service;
    }

    @GetMapping("/reviews")
    @PreAuthorize("hasAuthority('governance:read') or hasAuthority('review:manage')")
    List<CampaignResponse> campaigns() {
        return service.campaigns().stream().map(this::toResponse).toList();
    }

    @PostMapping("/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('review:manage')")
    CampaignResponse create(@Valid @RequestBody CampaignRequest r) {
        return toResponse(service.createCampaign(r.name(), r.description(), r.scope(), r.scopeRef(),
                r.reviewerStrategy(), r.specificReviewerId(), r.fallbackReviewerId(), r.dueAt(), r.autoRevoke(),
                r.recurrenceMonths()));
    }

    @GetMapping("/reviews/{id}")
    @PreAuthorize("hasAuthority('governance:read') or hasAuthority('review:manage')")
    CampaignResponse get(@PathVariable UUID id) {
        return toResponse(service.get(id));
    }

    @GetMapping("/reviews/{id}/items")
    @PreAuthorize("hasAuthority('governance:read') or hasAuthority('review:manage')")
    List<ItemResponse> items(@PathVariable UUID id) {
        return service.itemsOf(id).stream().map(ItemResponse::of).toList();
    }

    @PostMapping("/reviews/{id}/launch")
    @PreAuthorize("hasAuthority('review:manage')")
    CampaignResponse launch(@PathVariable UUID id) {
        return toResponse(service.launch(id));
    }

    @PostMapping("/reviews/{id}/complete")
    @PreAuthorize("hasAuthority('review:manage')")
    CampaignResponse complete(@PathVariable UUID id) {
        return toResponse(service.complete(id));
    }

    @PostMapping("/reviews/{id}/cancel")
    @PreAuthorize("hasAuthority('review:manage')")
    CampaignResponse cancel(@PathVariable UUID id) {
        return toResponse(service.cancel(id));
    }

    @GetMapping("/reviews/{id}/evidence")
    @PreAuthorize("hasAuthority('governance:read')")
    void evidence(@PathVariable UUID id, HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"access-review-" + id + ".csv\"");
        OutputStreamWriter w = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        service.evidenceCsv(id, w);
        w.flush();
    }

    /** Reviewer inbox (any identity may be a reviewer). */
    @GetMapping("/my-review-items")
    PageResponse<ItemResponse> myItems(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(service.myPending(Pagination.of(page, size, Sort.by("createdAt"))), ItemResponse::of);
    }

    @PostMapping("/review-items/{itemId}/decision")
    ItemResponse decide(@PathVariable UUID itemId, @Valid @RequestBody DecisionRequest r) {
        return ItemResponse.of(service.decide(itemId, r.decision(), r.comment()));
    }

    @GetMapping("/findings")
    @PreAuthorize("hasAuthority('governance:read')")
    PageResponse<FindingResponse> findings(@RequestParam(required = false) Finding.Status status,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(service.findings(status, Pagination.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt"))), FindingResponse::of);
    }

    @PostMapping("/findings/scan")
    @PreAuthorize("hasAuthority('review:manage')")
    Map<String, Integer> scan() {
        return Map.of("opened", service.scanFindings());
    }

    @PostMapping("/findings/{id}/resolve")
    @PreAuthorize("hasAuthority('review:manage')")
    FindingResponse resolve(@PathVariable UUID id, @Valid @RequestBody ResolveRequest r) {
        return FindingResponse.of(service.resolveFinding(id, r.status(), r.resolution()));
    }

    private CampaignResponse toResponse(AccessReview r) {
        return new CampaignResponse(r.getId(), r.getName(), r.getDescription(), r.getScope().name(), r.getScopeRef(),
                r.getReviewerStrategy().name(), r.getDueAt(), r.getStatus().name(), r.isAutoRevoke(),
                r.getRecurrenceMonths(), r.getLaunchedAt(), r.getCompletedAt(), service.summary(r.getId()));
    }
}
