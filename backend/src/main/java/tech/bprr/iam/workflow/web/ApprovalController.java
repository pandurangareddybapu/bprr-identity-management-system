package tech.bprr.iam.workflow.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;
import tech.bprr.iam.workflow.internal.ApprovalProcess;
import tech.bprr.iam.workflow.internal.ApprovalStage;
import tech.bprr.iam.workflow.internal.ApprovalTask;
import tech.bprr.iam.workflow.internal.Delegation;
import tech.bprr.iam.workflow.internal.WorkflowService;

/** Approver inbox (manager/approver portal), process history and delegation. */
@RestController
@RequestMapping("/api/v1")
class ApprovalController {

    record TaskResponse(UUID id, UUID processId, String title, String subjectType, UUID subjectId,
                        UUID subjectIdentityId, UUID requesterId, String stage, String status, Instant dueAt,
                        UUID originalAssigneeId, Instant decidedAt, String decisionComment, Instant createdAt) {
    }

    record DecisionRequest(@NotNull Boolean approve, @Size(max = 2000) String comment) {
    }

    record ReassignRequest(@NotNull UUID assigneeId, @NotBlank @Size(max = 500) String reason) {
    }

    record DelegationRequest(@NotNull UUID delegateId, Instant validFrom, @NotNull Instant validUntil,
                             @Size(max = 500) String reason) {
    }

    record DelegationResponse(UUID id, UUID delegateId, Instant validFrom, Instant validUntil, String reason,
                              boolean revoked) {
        static DelegationResponse of(Delegation d) {
            return new DelegationResponse(d.getId(), d.getDelegateId(), d.getValidFrom(), d.getValidUntil(),
                    d.getReason(), d.isRevoked());
        }
    }

    record StageResponse(int order, String name, List<UUID> approverIds, int minApprovals, int approvals,
                         String status, int slaHours) {
    }

    record ProcessResponse(UUID id, String title, String subjectType, UUID subjectId, UUID requesterId,
                           UUID subjectIdentityId, String status, int currentStage, Instant expiresAt,
                           Instant completedAt, String outcomeComment, List<StageResponse> stages,
                           List<TaskResponse> tasks) {
    }

    private final WorkflowService workflow;

    ApprovalController(WorkflowService workflow) {
        this.workflow = workflow;
    }

    @GetMapping("/approvals/tasks")
    PageResponse<TaskResponse> inbox(@RequestParam(required = false) ApprovalTask.Status status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(workflow.inbox(Actors.requireIdentity(), status,
                Pagination.of(page, size, Sort.by(Sort.Direction.ASC, "dueAt"))), this::toResponse);
    }

    @PostMapping("/approvals/tasks/{id}/decision")
    TaskResponse decide(@PathVariable UUID id, @Valid @RequestBody DecisionRequest r) {
        workflow.decide(id, r.approve(), r.comment());
        return toResponse(workflow.task(id));
    }

    @PostMapping("/approvals/tasks/{id}/reassign")
    TaskResponse reassign(@PathVariable UUID id, @Valid @RequestBody ReassignRequest r) {
        return toResponse(workflow.reassign(id, r.assigneeId(), r.reason()));
    }

    @GetMapping("/approvals/processes/{id}")
    ProcessResponse process(@PathVariable UUID id) {
        ApprovalProcess p = workflow.process(id);
        UUID me = Actors.requireIdentity();
        List<ApprovalTask> tasks = workflow.tasksOf(id);
        boolean involved = me.equals(p.getRequesterId()) || me.equals(p.getSubjectIdentityId())
                || tasks.stream().anyMatch(t -> me.equals(t.getAssigneeId()) || me.equals(t.getOriginalAssigneeId()));
        if (!involved && !Actors.require().has(Permissions.WORKFLOW_ADMIN)
                && !Actors.require().has(Permissions.ACCESS_REQUEST_ADMIN)) {
            throw ApiException.forbidden("Not a participant of this process");
        }
        List<StageResponse> stages = workflow.stagesOf(id).stream().map((ApprovalStage s) -> new StageResponse(
                s.getOrder(), s.getName(), s.getApproverIds(), s.getMinApprovals(), s.getApprovals(),
                s.getStatus().name(), s.getSlaHours())).toList();
        return new ProcessResponse(p.getId(), p.getTitle(), p.getSubjectType(), p.getSubjectId(), p.getRequesterId(),
                p.getSubjectIdentityId(), p.getStatus().name(), p.getCurrentStage(), p.getExpiresAt(),
                p.getCompletedAt(), p.getOutcomeComment(), stages, tasks.stream().map(this::toResponse).toList());
    }

    @GetMapping("/me/delegations")
    List<DelegationResponse> delegations() {
        return workflow.delegationsOf(Actors.requireIdentity()).stream().map(DelegationResponse::of).toList();
    }

    @PostMapping("/me/delegations")
    @ResponseStatus(HttpStatus.CREATED)
    DelegationResponse delegate(@Valid @RequestBody DelegationRequest r) {
        return DelegationResponse.of(workflow.delegate(r.delegateId(), r.validFrom(), r.validUntil(), r.reason()));
    }

    @DeleteMapping("/me/delegations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable UUID id) {
        workflow.revokeDelegation(id);
    }

    private TaskResponse toResponse(ApprovalTask t) {
        ApprovalProcess p = workflow.process(t.getProcessId());
        String stage = workflow.stagesOf(p.getId()).stream().filter(s -> s.getId().equals(t.getStageId()))
                .map(ApprovalStage::getName).findFirst().orElse(null);
        return new TaskResponse(t.getId(), p.getId(), p.getTitle(), p.getSubjectType(), p.getSubjectId(),
                p.getSubjectIdentityId(), p.getRequesterId(), stage, t.getStatus().name(), t.getDueAt(),
                t.getOriginalAssigneeId(), t.getDecidedAt(), t.getDecisionComment(), t.getCreatedAt());
    }
}
