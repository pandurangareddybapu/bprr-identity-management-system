package tech.bprr.iam.workflow.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.workflow.ApprovalWorkflow;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalProcessCompleted;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalTaskAssigned;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalTaskReminder;
import tech.bprr.iam.workflow.WorkflowEvents.Outcome;

@Service
@Transactional
public class WorkflowService implements ApprovalWorkflow {

    private final ProcessRepository processes;
    private final StageRepository stages;
    private final TaskRepository tasks;
    private final DelegationRepository delegations;
    private final IdentityDirectory identities;
    private final AuthorizationService authorization;
    private final SubjectAttributesProvider subjects;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    WorkflowService(ProcessRepository processes, StageRepository stages, TaskRepository tasks,
                    DelegationRepository delegations, IdentityDirectory identities,
                    AuthorizationService authorization, SubjectAttributesProvider subjects, AuditLog audit,
                    ApplicationEventPublisher events) {
        this.processes = processes;
        this.stages = stages;
        this.tasks = tasks;
        this.delegations = delegations;
        this.identities = identities;
        this.authorization = authorization;
        this.subjects = subjects;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ API

    @Override
    public UUID start(StartApproval c) {
        if (c.stages() == null || c.stages().isEmpty()) {
            throw ApiException.badRequest("no_stages", "At least one approval stage is required");
        }
        Duration maxAge = c.maxAge() == null ? Duration.ofDays(30) : c.maxAge();
        ApprovalProcess p = processes.save(new ApprovalProcess(c.subjectType(), c.subjectId(), c.title(),
                c.requesterId(), c.subjectIdentityId(), Instant.now().plus(maxAge)));
        int order = 0;
        for (StageSpec spec : c.stages()) {
            List<UUID> eligible = eligibleApprovers(spec.approverIds(), c.requesterId(), c.subjectIdentityId());
            if (eligible.isEmpty() && spec.escalationApproverId() != null) {
                eligible = eligibleApprovers(List.of(spec.escalationApproverId()), c.requesterId(),
                        c.subjectIdentityId());
            }
            if (eligible.isEmpty()) {
                eligible = eligibleApprovers(authorization.identitiesWithPermission(Permissions.WORKFLOW_ADMIN),
                        c.requesterId(), c.subjectIdentityId());
            }
            if (eligible.isEmpty()) {
                throw ApiException.rule("no_eligible_approver", "No eligible approver for stage '" + spec.name()
                        + "' (requester and beneficiary cannot approve)");
            }
            int quorum = Math.clamp(spec.minApprovals(), 1, eligible.size());
            stages.save(new ApprovalStage(p.getId(), order++, spec.name(), eligible, quorum,
                    Math.clamp(spec.slaHours(), 1, 24 * 14), spec.escalationApproverId()));
        }
        stages.flush();
        activateStage(p, 0);
        audit.record(AuditEntry.of("workflow.process_started", "approval_process", p.getId())
                .subject(c.subjectIdentityId()).detail("subjectType", c.subjectType())
                .detail("subjectId", c.subjectId()).detail("stages", c.stages().size()).build());
        return p.getId();
    }

    @Override
    public void cancel(UUID processId, String reason) {
        ApprovalProcess p = load(processId);
        if (!p.pending()) {
            return;
        }
        finish(p, ApprovalProcess.Status.CANCELLED, Outcome.CANCELLED, reason);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProcessSummary> find(UUID processId) {
        return processes.findById(processId).map(p -> new ProcessSummary(p.getId(), p.getSubjectType(),
                p.getSubjectId(), p.getStatus().name(), p.getCurrentStage(),
                stages.findByProcessIdOrderByOrder(p.getId()).size()));
    }

    // ------------------------------------------------------------------ inbox and decisions

    @Transactional(readOnly = true)
    public Page<ApprovalTask> inbox(UUID assignee, ApprovalTask.Status status, Pageable pageable) {
        return status == null ? tasks.findByAssigneeId(assignee, pageable)
                : tasks.findByAssigneeIdAndStatus(assignee, status, pageable);
    }

    @Transactional(readOnly = true)
    public ApprovalProcess process(UUID id) {
        return load(id);
    }

    @Transactional(readOnly = true)
    public List<ApprovalStage> stagesOf(UUID processId) {
        return stages.findByProcessIdOrderByOrder(processId);
    }

    @Transactional(readOnly = true)
    public List<ApprovalTask> tasksOf(UUID processId) {
        return tasks.findByProcessIdOrderByCreatedAt(processId);
    }

    @Transactional(readOnly = true)
    public ApprovalTask task(UUID id) {
        return tasks.findById(id).orElseThrow(() -> ApiException.notFound("Task", id));
    }

    public void decide(UUID taskId, boolean approve, String comment) {
        UUID me = Actors.requireIdentity();
        ApprovalTask task = task(taskId);
        if (!task.getAssigneeId().equals(me)) {
            throw ApiException.forbidden("Only the assignee can decide this task");
        }
        ApprovalProcess p = load(task.getProcessId());
        if (!p.pending()) {
            throw ApiException.rule("process_closed", "The approval process is closed");
        }
        if (me.equals(p.getRequesterId()) || me.equals(p.getSubjectIdentityId())) {
            throw ApiException.rule("self_approval", "You cannot approve your own request");
        }
        if (!approve && (comment == null || comment.isBlank())) {
            throw ApiException.badRequest("comment_required", "A comment is required when rejecting");
        }
        task.decide(approve, comment);
        ApprovalStage stage = stages.findById(task.getStageId()).orElseThrow();
        audit.record(AuditEntry.of(approve ? "workflow.task_approved" : "workflow.task_rejected", "approval_task",
                taskId).subject(p.getSubjectIdentityId()).detail("processId", p.getId())
                .detail("stage", stage.getName()).reason(comment).build());
        if (!approve) {
            stage.reject();
            finish(p, ApprovalProcess.Status.REJECTED, Outcome.REJECTED, comment);
            return;
        }
        if (stage.recordApproval()) {
            closeOpenTasks(stage.getId(), ApprovalTask.Status.CANCELLED, "stage quorum reached");
            Optional<ApprovalStage> next = stages.findByProcessIdAndOrder(p.getId(), stage.getOrder() + 1);
            if (next.isPresent()) {
                activateStage(p, next.get().getOrder());
            } else {
                finish(p, ApprovalProcess.Status.APPROVED, Outcome.APPROVED, comment);
            }
        }
    }

    public ApprovalTask reassign(UUID taskId, UUID newAssignee, String reason) {
        UUID me = Actors.requireIdentity();
        ApprovalTask task = task(taskId);
        boolean admin = Actors.require().has(Permissions.WORKFLOW_ADMIN);
        if (!task.getAssigneeId().equals(me) && !admin) {
            throw ApiException.forbidden("Only the assignee or a workflow administrator can reassign");
        }
        ApprovalProcess p = load(task.getProcessId());
        if (eligibleApprovers(List.of(newAssignee), p.getRequesterId(), p.getSubjectIdentityId()).isEmpty()) {
            throw ApiException.rule("ineligible_assignee", "The new assignee is not an eligible approver");
        }
        task.close(ApprovalTask.Status.REASSIGNED, reason);
        ApprovalTask created = tasks.save(new ApprovalTask(p.getId(), task.getStageId(), newAssignee,
                task.getOriginalAssigneeId() == null ? task.getAssigneeId() : task.getOriginalAssigneeId(),
                task.getDueAt()));
        audit.record(AuditEntry.of("workflow.task_reassigned", "approval_task", taskId)
                .detail("to", newAssignee).reason(reason).build());
        events.publishEvent(new ApprovalTaskAssigned(TenantContext.require(), created.getId(), p.getId(),
                newAssignee, p.getTitle(), created.getDueAt(), false));
        return created;
    }

    // ------------------------------------------------------------------ delegation

    @Transactional(readOnly = true)
    public List<Delegation> delegationsOf(UUID delegator) {
        return delegations.findByDelegatorIdOrderByValidFromDesc(delegator);
    }

    public Delegation delegate(UUID delegateId, Instant from, Instant until, String reason) {
        UUID me = Actors.requireIdentity();
        if (me.equals(delegateId)) {
            throw ApiException.badRequest("invalid_delegate", "You cannot delegate to yourself");
        }
        if (identities.find(delegateId).filter(i -> i.status() == LifecycleStatus.ACTIVE).isEmpty()) {
            throw ApiException.rule("invalid_delegate", "Delegate must be an active identity");
        }
        Instant start = from == null ? Instant.now() : from;
        if (until == null || !until.isAfter(start) || until.isAfter(start.plus(180, ChronoUnit.DAYS))) {
            throw ApiException.badRequest("invalid_period", "Delegation must end after it starts and last <= 180 days");
        }
        Delegation d = delegations.save(new Delegation(me, delegateId, start, until, reason));
        audit.record(AuditEntry.of("workflow.delegation_created", "delegation", d.getId()).detail("delegate",
                delegateId).detail("until", until).build());
        return d;
    }

    public void revokeDelegation(UUID id) {
        Delegation d = delegations.findById(id).filter(x -> x.getDelegatorId().equals(Actors.requireIdentity()))
                .orElseThrow(() -> ApiException.notFound("Delegation", id));
        d.revoke();
        audit.record(AuditEntry.of("workflow.delegation_revoked", "delegation", id).build());
    }

    // ------------------------------------------------------------------ SLA processing (scheduler)

    public void processSla() {
        Instant now = Instant.now();
        for (ApprovalProcess p : processes.findExpired(now)) {
            finish(p, ApprovalProcess.Status.EXPIRED, Outcome.EXPIRED, "approval not completed in time");
        }
        for (ApprovalTask t : tasks.findOverdue(now)) {
            ApprovalProcess p = load(t.getProcessId());
            if (!p.pending()) {
                continue;
            }
            ApprovalStage stage = stages.findById(t.getStageId()).orElseThrow();
            Instant escalateAt = t.getDueAt().plus(stage.getSlaHours(), ChronoUnit.HOURS);
            if (t.getRemindedAt() == null) {
                t.reminded();
                events.publishEvent(new ApprovalTaskReminder(TenantContext.require(), t.getId(), t.getAssigneeId(),
                        p.getTitle(), t.getDueAt()));
            } else if (now.isAfter(escalateAt)) {
                UUID target = stage.getEscalationApproverId() != null ? stage.getEscalationApproverId()
                        : subjects.managerOf(t.getAssigneeId()).orElse(null);
                if (target == null || eligibleApprovers(List.of(target), p.getRequesterId(),
                        p.getSubjectIdentityId()).isEmpty() || target.equals(t.getAssigneeId())) {
                    continue;
                }
                t.close(ApprovalTask.Status.ESCALATED, "SLA exceeded");
                ApprovalTask escalated = tasks.save(new ApprovalTask(p.getId(), stage.getId(), target,
                        t.getAssigneeId(), now.plus(stage.getSlaHours(), ChronoUnit.HOURS)));
                audit.record(AuditEntry.of("workflow.task_escalated", "approval_task", t.getId())
                        .detail("to", target).build());
                events.publishEvent(new ApprovalTaskAssigned(TenantContext.require(), escalated.getId(), p.getId(),
                        target, p.getTitle(), escalated.getDueAt(), true));
            }
        }
    }

    // ------------------------------------------------------------------ internals

    private void activateStage(ApprovalProcess p, int order) {
        ApprovalStage stage = stages.findByProcessIdAndOrder(p.getId(), order).orElseThrow();
        p.advanceTo(order);
        stage.activate();
        Instant due = Instant.now().plus(stage.getSlaHours(), ChronoUnit.HOURS);
        Set<UUID> assigned = new LinkedHashSet<>();
        for (UUID approver : stage.getApproverIds()) {
            UUID assignee = activeDelegate(approver).filter(d -> !d.equals(p.getRequesterId())
                    && !d.equals(p.getSubjectIdentityId())).orElse(approver);
            if (!assigned.add(assignee)) {
                continue;
            }
            ApprovalTask t = tasks.save(new ApprovalTask(p.getId(), stage.getId(), assignee,
                    assignee.equals(approver) ? null : approver, due));
            events.publishEvent(new ApprovalTaskAssigned(TenantContext.require(), t.getId(), p.getId(), assignee,
                    p.getTitle(), due, false));
        }
    }

    private Optional<UUID> activeDelegate(UUID approver) {
        Instant now = Instant.now();
        return delegations.findByDelegatorIdAndRevokedFalse(approver).stream().filter(d -> d.activeAt(now))
                .map(Delegation::getDelegateId).findFirst();
    }

    private void finish(ApprovalProcess p, ApprovalProcess.Status status, Outcome outcome, String comment) {
        p.complete(status, comment);
        for (ApprovalStage s : stages.findByProcessIdOrderByOrder(p.getId())) {
            if (status != ApprovalProcess.Status.APPROVED) {
                s.cancel();
            }
            closeOpenTasks(s.getId(), ApprovalTask.Status.CANCELLED, "process " + status.name().toLowerCase());
        }
        audit.record(AuditEntry.of("workflow.process_" + status.name().toLowerCase(), "approval_process", p.getId())
                .subject(p.getSubjectIdentityId()).detail("subjectType", p.getSubjectType())
                .detail("subjectId", p.getSubjectId()).reason(comment).build());
        events.publishEvent(new ApprovalProcessCompleted(TenantContext.require(), p.getId(), p.getSubjectType(),
                p.getSubjectId(), outcome, p.getRequesterId(), comment));
    }

    private void closeOpenTasks(UUID stageId, ApprovalTask.Status status, String why) {
        tasks.findByStageIdAndStatus(stageId, ApprovalTask.Status.PENDING).forEach(t -> t.close(status, why));
    }

    private List<UUID> eligibleApprovers(List<UUID> candidates, UUID requester, UUID beneficiary) {
        List<UUID> out = new ArrayList<>();
        if (candidates == null) {
            return out;
        }
        for (UUID c : new LinkedHashSet<>(candidates)) {
            if (c == null || c.equals(requester) || c.equals(beneficiary)) {
                continue;
            }
            identities.find(c).filter(i -> i.status() == LifecycleStatus.ACTIVE).ifPresent(i -> out.add(i.id()));
        }
        return out;
    }

    private ApprovalProcess load(UUID id) {
        return processes.findById(id).orElseThrow(() -> ApiException.notFound("Approval process", id));
    }
}
