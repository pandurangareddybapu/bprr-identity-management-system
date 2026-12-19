package tech.bprr.iam.accessrequest.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.accessrequest.AccessRequestEvents.AccessRequestDecided;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.AuthorizationService.RoleSummary;
import tech.bprr.iam.authorization.AuthorizationService.SodViolation;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.workflow.ApprovalWorkflow;
import tech.bprr.iam.workflow.ApprovalWorkflow.StageSpec;
import tech.bprr.iam.workflow.ApprovalWorkflow.StartApproval;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalProcessCompleted;

@Service
@Transactional
public class AccessRequestService {

    static final String SUBJECT_TYPE = "ACCESS_REQUEST";
    static final int MAX_ROLES_PER_REQUEST = 10;

    private final AccessRequestRepository requests;
    private final AccessRequestItemRepository items;
    private final AuthorizationService authorization;
    private final ApplicationDirectory applications;
    private final IdentityDirectory identities;
    private final SubjectAttributesProvider subjects;
    private final ApprovalWorkflow workflow;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    AccessRequestService(AccessRequestRepository requests, AccessRequestItemRepository items,
                         AuthorizationService authorization, ApplicationDirectory applications,
                         IdentityDirectory identities, SubjectAttributesProvider subjects, ApprovalWorkflow workflow,
                         AuditLog audit, ApplicationEventPublisher events) {
        this.requests = requests;
        this.items = items;
        this.authorization = authorization;
        this.applications = applications;
        this.identities = identities;
        this.subjects = subjects;
        this.workflow = workflow;
        this.audit = audit;
        this.events = events;
    }

    public AccessRequest submit(UUID subjectId, List<UUID> roleIds, String justification, Integer days,
                                UUID resubmittedFrom) {
        CurrentActor actor = Actors.require();
        UUID requester = Actors.requireIdentity();
        UUID subject = subjectId == null ? requester : subjectId;
        if (!subject.equals(requester) && !actor.has(Permissions.ACCESS_REQUEST_ADMIN)
                && !subjects.managerOf(subject).map(requester::equals).orElse(false)) {
            throw ApiException.forbidden("You may request access only for yourself or your direct reports");
        }
        IdentitySummary target = identities.require(subject);
        if (target.status() != LifecycleStatus.ACTIVE && target.status() != LifecycleStatus.INVITED) {
            throw ApiException.rule("identity_inactive", "Access can only be requested for active identities");
        }
        Set<UUID> unique = new LinkedHashSet<>(roleIds);
        if (unique.isEmpty() || unique.size() > MAX_ROLES_PER_REQUEST) {
            throw ApiException.badRequest("invalid_items", "Request 1-" + MAX_ROLES_PER_REQUEST + " roles");
        }
        if (days != null && (days < 1 || days > 3650)) {
            throw ApiException.badRequest("invalid_duration", "Duration must be 1-3650 days");
        }
        List<RoleSummary> roles = authorization.findRoles(unique);
        if (roles.size() != unique.size()) {
            throw ApiException.badRequest("unknown_role", "One or more roles do not exist");
        }
        Set<UUID> held = authorization.activeAssignments(subject).stream()
                .map(AuthorizationService.AssignmentSummary::roleId).collect(Collectors.toSet());
        for (RoleSummary r : roles) {
            if (!r.requestable() || !"ACTIVE".equals(r.status())) {
                throw ApiException.rule("not_requestable", "Role '" + r.name() + "' is not requestable");
            }
            if (held.contains(r.id())) {
                throw ApiException.rule("already_assigned", "Role '" + r.name() + "' is already assigned");
            }
            if (r.applicationId() != null && !applications.require(r.applicationId()).active()) {
                throw ApiException.rule("application_inactive", "Application for role '" + r.name()
                        + "' is not active");
            }
        }
        List<SodViolation> violations = authorization.checkSod(subject, unique);
        List<SodViolation> unmitigable = violations.stream().filter(v -> v.blocking() && !v.mitigationAllowed())
                .toList();
        if (!unmitigable.isEmpty()) {
            throw ApiException.rule("sod_violation", "Request conflicts with separation-of-duties rule(s): "
                    + unmitigable.stream().map(SodViolation::ruleName).collect(Collectors.joining(", ")));
        }

        AccessRequest request = requests.save(new AccessRequest(requester, subject, justification, days,
                resubmittedFrom));
        roles.forEach(r -> items.save(new AccessRequestItem(request.getId(), r.id(), r.name())));

        List<StageSpec> stages = new ArrayList<>();
        subjects.managerOf(subject).or(() -> subjects.sponsorOf(subject))
                .ifPresent(m -> stages.add(new StageSpec("Manager approval", List.of(m), 1, 48, null)));
        Set<UUID> owners = new LinkedHashSet<>();
        for (RoleSummary r : roles) {
            if (r.ownerIdentityId() != null) {
                owners.add(r.ownerIdentityId());
            } else if (r.applicationId() != null) {
                owners.add(applications.require(r.applicationId()).ownerIdentityId());
            }
        }
        if (!owners.isEmpty()) {
            stages.add(new StageSpec("Role / application owner approval", List.copyOf(owners), owners.size(), 72,
                    null));
        }
        if (roles.stream().anyMatch(RoleSummary::privileged)) {
            stages.add(new StageSpec("Security approval (privileged access)",
                    authorization.identitiesWithPermission(Permissions.APPROVE_PRIVILEGED), 1, 24, null));
        }
        boolean mitigation = violations.stream().anyMatch(SodViolation::blocking);
        if (mitigation) {
            stages.add(new StageSpec("Separation-of-duties risk acceptance",
                    authorization.identitiesWithPermission(Permissions.POLICY_MANAGE), 1, 72, null));
        }
        if (stages.isEmpty()) {
            stages.add(new StageSpec("Access administrator approval",
                    authorization.identitiesWithPermission(Permissions.ACCESS_REQUEST_ADMIN), 1, 72, null));
        }
        String title = "Access request: " + roles.stream().map(RoleSummary::name).collect(Collectors.joining(", "))
                + " for " + target.displayName();
        UUID processId = workflow.start(new StartApproval(SUBJECT_TYPE, request.getId(), title, requester, subject,
                stages, Duration.ofDays(30)));
        List<Map<String, Object>> findings = violations.stream().map(v -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rule", v.ruleName());
            m.put("severity", v.severity());
            m.put("roleId", v.candidateRoleId());
            m.put("conflictingRoleId", v.conflictingRoleId());
            m.put("blocking", v.blocking());
            return m;
        }).toList();
        request.attachProcess(processId, findings);
        audit.record(AuditEntry.of("access_request.submitted", "access_request", request.getId()).subject(subject)
                .detail("roles", roles.stream().map(RoleSummary::name).toList()).detail("days", days)
                .detail("sodFindings", findings.size()).reason(justification).build());
        return request;
    }

    public AccessRequest cancel(UUID requestId, String reason) {
        AccessRequest r = load(requestId);
        UUID me = Actors.requireIdentity();
        if (!me.equals(r.getRequesterId()) && !Actors.require().has(Permissions.ACCESS_REQUEST_ADMIN)) {
            throw ApiException.forbidden("Only the requester can cancel this request");
        }
        r.decided(AccessRequest.Status.CANCELLED, reason);
        items.findByRequestId(requestId).forEach(AccessRequestItem::notGranted);
        workflow.cancel(r.getApprovalProcessId(), reason);
        audit.record(AuditEntry.of("access_request.cancelled", "access_request", requestId)
                .subject(r.getSubjectIdentityId()).reason(reason).build());
        return r;
    }

    public AccessRequest resubmit(UUID requestId, String justification) {
        AccessRequest previous = load(requestId);
        if (previous.getStatus() != AccessRequest.Status.REJECTED && previous.getStatus() != AccessRequest.Status.EXPIRED) {
            throw ApiException.rule("not_resubmittable", "Only rejected or expired requests can be resubmitted");
        }
        if (!Actors.requireIdentity().equals(previous.getRequesterId())) {
            throw ApiException.forbidden("Only the original requester can resubmit");
        }
        List<UUID> roles = items.findByRequestId(requestId).stream().map(AccessRequestItem::getRoleId).toList();
        return submit(previous.getSubjectIdentityId(), roles, justification, previous.getRequestedDays(), requestId);
    }

    @ApplicationModuleListener
    void on(ApprovalProcessCompleted e) {
        if (!SUBJECT_TYPE.equals(e.subjectType())) {
            return;
        }
        AccessRequest r = requests.findById(e.subjectId()).orElse(null);
        if (r == null || r.getStatus() != AccessRequest.Status.PENDING_APPROVAL) {
            return; // already handled (idempotent re-delivery) or cancelled by requester
        }
        switch (e.outcome()) {
            case APPROVED -> fulfil(r, e.comment());
            case REJECTED -> close(r, AccessRequest.Status.REJECTED, e.comment());
            case EXPIRED -> close(r, AccessRequest.Status.EXPIRED, e.comment());
            case CANCELLED -> close(r, AccessRequest.Status.CANCELLED, e.comment());
        }
    }

    private void close(AccessRequest r, AccessRequest.Status status, String comment) {
        r.decided(status, comment);
        items.findByRequestId(r.getId()).forEach(AccessRequestItem::notGranted);
        audit.record(AuditEntry.of("access_request." + status.name().toLowerCase(), "access_request", r.getId())
                .subject(r.getSubjectIdentityId()).reason(comment).build());
        events.publishEvent(new AccessRequestDecided(TenantContext.require(), r.getId(), r.getRequesterId(),
                r.getSubjectIdentityId(), status.name(), comment));
    }

    private void fulfil(AccessRequest r, String comment) {
        r.decided(AccessRequest.Status.APPROVED, comment);
        Instant until = r.getRequestedDays() == null ? null : Instant.now().plus(r.getRequestedDays(), ChronoUnit.DAYS);
        int granted = 0;
        List<AccessRequestItem> list = items.findByRequestId(r.getId());
        for (AccessRequestItem item : list) {
            try {
                var a = authorization.assign(new AssignCommand(r.getSubjectIdentityId(), item.getRoleId(), null, until,
                        AssignmentSource.ACCESS_REQUEST, r.getId().toString(), null, r.getJustification(),
                        r.requiresMitigation()));
                item.granted(a.id());
                granted++;
            } catch (ApiException ex) {
                item.failed(ex.getMessage());
            }
        }
        AccessRequest.Status status = granted == list.size() ? AccessRequest.Status.FULFILLED
                : granted == 0 ? AccessRequest.Status.FAILED : AccessRequest.Status.PARTIALLY_FULFILLED;
        r.fulfilled(status);
        audit.record(AuditEntry.of("access_request.fulfilled", "access_request", r.getId())
                .subject(r.getSubjectIdentityId()).detail("status", status).detail("granted", granted).build());
        events.publishEvent(new AccessRequestDecided(TenantContext.require(), r.getId(), r.getRequesterId(),
                r.getSubjectIdentityId(), status.name(), comment));
    }

    @Transactional(readOnly = true)
    public Page<AccessRequest> mine(Pageable pageable) {
        UUID me = Actors.requireIdentity();
        return requests.findByRequesterIdOrSubjectIdentityId(me, me, pageable);
    }

    @Transactional(readOnly = true)
    public Page<AccessRequest> all(AccessRequest.Status status, Pageable pageable) {
        return status == null ? requests.findAll(pageable) : requests.findByStatus(status, pageable);
    }

    @Transactional(readOnly = true)
    public AccessRequest get(UUID id) {
        AccessRequest r = load(id);
        UUID me = Actors.requireIdentity();
        if (!me.equals(r.getRequesterId()) && !me.equals(r.getSubjectIdentityId())
                && !Actors.require().has(Permissions.ACCESS_REQUEST_ADMIN)
                && !Actors.require().has(Permissions.WORKFLOW_ADMIN)) {
            // approvers see request details through the approval process endpoint
            throw ApiException.forbidden("Not permitted to view this request");
        }
        return r;
    }

    @Transactional(readOnly = true)
    public List<AccessRequestItem> itemsOf(UUID requestId) {
        return items.findByRequestId(requestId);
    }

    private AccessRequest load(UUID id) {
        return requests.findById(id).orElseThrow(() -> ApiException.notFound("Access request", id));
    }
}
