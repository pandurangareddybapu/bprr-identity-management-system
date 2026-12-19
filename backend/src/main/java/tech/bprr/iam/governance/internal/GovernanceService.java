package tech.bprr.iam.governance.internal;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSummary;
import tech.bprr.iam.authorization.AuthorizationService.RoleSummary;
import tech.bprr.iam.governance.GovernanceEvents.FindingOpened;
import tech.bprr.iam.governance.GovernanceEvents.ReviewAssigned;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;
import tech.bprr.iam.shared.web.Csv;

@Service
@Transactional
public class GovernanceService {

    private final ReviewRepository reviews;
    private final ReviewItemRepository items;
    private final FindingRepository findings;
    private final AuthorizationService authorization;
    private final ApplicationDirectory applications;
    private final IdentityDirectory identities;
    private final SubjectAttributesProvider subjects;
    private final TenantRegistry tenants;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    GovernanceService(ReviewRepository reviews, ReviewItemRepository items, FindingRepository findings,
                      AuthorizationService authorization, ApplicationDirectory applications,
                      IdentityDirectory identities, SubjectAttributesProvider subjects, TenantRegistry tenants,
                      AuditLog audit, ApplicationEventPublisher events) {
        this.reviews = reviews;
        this.items = items;
        this.findings = findings;
        this.authorization = authorization;
        this.applications = applications;
        this.identities = identities;
        this.subjects = subjects;
        this.tenants = tenants;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ campaigns

    public AccessReview createCampaign(String name, String description, AccessReview.Scope scope, UUID scopeRef,
                                       AccessReview.ReviewerStrategy strategy, UUID specificReviewer,
                                       UUID fallbackReviewer, Instant dueAt, boolean autoRevoke,
                                       Integer recurrenceMonths) {
        if ((scope == AccessReview.Scope.APPLICATION || scope == AccessReview.Scope.ROLE) && scopeRef == null) {
            throw ApiException.badRequest("scope_ref_required", "Application/role campaigns need scopeRef");
        }
        if (scope == AccessReview.Scope.APPLICATION) {
            applications.require(scopeRef);
        }
        if (scope == AccessReview.Scope.ROLE && authorization.findRole(scopeRef).isEmpty()) {
            throw ApiException.badRequest("unknown_role", "Role not found");
        }
        if (strategy == AccessReview.ReviewerStrategy.SPECIFIC && specificReviewer == null) {
            throw ApiException.badRequest("reviewer_required", "Specific reviewer required");
        }
        if (dueAt == null || dueAt.isBefore(Instant.now().plus(1, ChronoUnit.DAYS))) {
            throw ApiException.badRequest("invalid_due_date", "Due date must be at least one day in the future");
        }
        requireActive(fallbackReviewer);
        if (specificReviewer != null) {
            requireActive(specificReviewer);
        }
        AccessReview r = reviews.save(new AccessReview(name, description, scope, scopeRef, strategy,
                specificReviewer, fallbackReviewer, dueAt, autoRevoke, recurrenceMonths));
        audit.record(AuditEntry.of("governance.review_created", "access_review", r.getId()).detail("name", name)
                .detail("scope", scope).detail("strategy", strategy).build());
        return r;
    }

    /** Snapshots in-scope active assignments and assigns each to a reviewer. */
    public AccessReview launch(UUID reviewId) {
        AccessReview r = load(reviewId);
        r.launch();
        List<AssignmentSummary> population = switch (r.getScope()) {
            case ALL -> authorization.allActiveAssignments();
            case APPLICATION -> authorization.activeAssignmentsForApplication(r.getScopeRef());
            case ROLE -> authorization.activeAssignmentsForRoles(List.of(r.getScopeRef()));
            case PRIVILEGED -> authorization.activeAssignmentsPrivileged();
        };
        Map<UUID, Integer> perReviewer = new HashMap<>();
        for (AssignmentSummary a : population) {
            if (a.source() == AssignmentSource.SYSTEM) {
                continue; // platform-managed bootstrap grants are reviewed through tenant administration
            }
            UUID reviewer = reviewerFor(r, a);
            items.save(new AccessReviewItem(r.getId(), a.id(), a.identityId(), a.roleId(), a.roleName(),
                    a.privileged(), reviewer));
            perReviewer.merge(reviewer, 1, Integer::sum);
        }
        perReviewer.forEach((reviewer, count) -> events.publishEvent(new ReviewAssigned(TenantContext.require(),
                r.getId(), reviewer, r.getName(), count, r.getDueAt())));
        audit.record(AuditEntry.of("governance.review_launched", "access_review", reviewId)
                .detail("items", population.size()).detail("reviewers", perReviewer.size()).build());
        return r;
    }

    private UUID reviewerFor(AccessReview r, AssignmentSummary a) {
        UUID candidate = switch (r.getReviewerStrategy()) {
            case SPECIFIC -> r.getSpecificReviewerId();
            case MANAGER -> subjects.managerOf(a.identityId()).orElse(null);
            case ROLE_OWNER -> authorization.findRole(a.roleId()).map(RoleSummary::ownerIdentityId).orElse(null);
            case APPLICATION_OWNER -> a.applicationId() == null ? null
                    : applications.find(a.applicationId()).map(ApplicationDirectory.ApplicationSummary::ownerIdentityId)
                    .orElse(null);
        };
        // Reviewers never certify their own access.
        if (candidate == null || candidate.equals(a.identityId())
                || identities.find(candidate).filter(i -> i.status() == LifecycleStatus.ACTIVE).isEmpty()) {
            candidate = r.getFallbackReviewerId().equals(a.identityId()) ? null : r.getFallbackReviewerId();
        }
        if (candidate == null) {
            List<UUID> officers = authorization.identitiesWithPermission(Permissions.REVIEW_MANAGE).stream()
                    .filter(id -> !id.equals(a.identityId())).toList();
            if (officers.isEmpty()) {
                throw ApiException.rule("no_reviewer", "No eligible reviewer for identity " + a.identityId());
            }
            candidate = officers.getFirst();
        }
        return candidate;
    }

    public AccessReviewItem decide(UUID itemId, AccessReviewItem.Decision decision, String comment) {
        if (decision != AccessReviewItem.Decision.CERTIFY && decision != AccessReviewItem.Decision.REVOKE) {
            throw ApiException.badRequest("invalid_decision", "Decision must be CERTIFY or REVOKE");
        }
        UUID me = Actors.requireIdentity();
        AccessReviewItem item = items.findById(itemId).orElseThrow(() -> ApiException.notFound("Review item", itemId));
        AccessReview review = load(item.getReviewId());
        if (review.getStatus() != AccessReview.Status.ACTIVE) {
            throw ApiException.rule("review_closed", "Campaign is not active");
        }
        if (!item.getReviewerId().equals(me)) {
            throw ApiException.forbidden("Item is assigned to another reviewer");
        }
        if (item.getIdentityId().equals(me)) {
            throw ApiException.rule("self_review", "You cannot certify your own access");
        }
        if (decision == AccessReviewItem.Decision.REVOKE && (comment == null || comment.isBlank())) {
            throw ApiException.badRequest("comment_required", "A comment is required to revoke access");
        }
        Optional<AssignmentSummary> assignment = authorization.findAssignment(item.getAssignmentId())
                .filter(a -> "ACTIVE".equals(a.status()));
        if (assignment.isEmpty()) {
            item.decide(AccessReviewItem.Decision.NO_LONGER_ASSIGNED, "assignment already ended", me);
            return item;
        }
        item.decide(decision, comment, me);
        if (decision == AccessReviewItem.Decision.REVOKE) {
            authorization.revoke(item.getAssignmentId(), "access review: " + comment, AssignmentSource.REVIEW);
        }
        audit.record(AuditEntry.of("governance.review_decision", "access_review_item", itemId)
                .subject(item.getIdentityId()).detail("decision", decision).detail("role", item.getRoleName())
                .detail("reviewId", review.getId()).reason(comment).build());
        return item;
    }

    /** Closes a campaign; undecided items are revoked when auto-revoke is enabled. */
    public AccessReview complete(UUID reviewId) {
        AccessReview r = load(reviewId);
        if (r.getStatus() != AccessReview.Status.ACTIVE) {
            throw ApiException.rule("invalid_state", "Only active campaigns can be completed");
        }
        for (AccessReviewItem item : items.findByReviewIdAndDecision(reviewId, AccessReviewItem.Decision.PENDING)) {
            boolean active = authorization.findAssignment(item.getAssignmentId())
                    .filter(a -> "ACTIVE".equals(a.status())).isPresent();
            if (!active) {
                item.decide(AccessReviewItem.Decision.NO_LONGER_ASSIGNED, "assignment already ended", Actors.SYSTEM);
            } else if (r.isAutoRevoke()) {
                item.decide(AccessReviewItem.Decision.NOT_REVIEWED_REVOKED, "not reviewed by due date",
                        Actors.SYSTEM);
                authorization.revoke(item.getAssignmentId(), "access review not completed", AssignmentSource.REVIEW);
            } else {
                item.decide(AccessReviewItem.Decision.NOT_REVIEWED_KEPT, "not reviewed by due date", Actors.SYSTEM);
            }
        }
        r.complete();
        audit.record(AuditEntry.of("governance.review_completed", "access_review", reviewId)
                .detail("summary", summary(reviewId)).build());
        if (r.getRecurrenceMonths() != null && r.getRecurrenceMonths() > 0) {
            Instant nextDue = r.getDueAt().atZone(java.time.ZoneOffset.UTC).plusMonths(r.getRecurrenceMonths())
                    .toInstant();
            createCampaign(r.getName(), r.getDescription(), r.getScope(), r.getScopeRef(), r.getReviewerStrategy(),
                    r.getSpecificReviewerId(), r.getFallbackReviewerId(),
                    nextDue.isAfter(Instant.now().plus(2, ChronoUnit.DAYS)) ? nextDue
                            : Instant.now().plus(30, ChronoUnit.DAYS), r.isAutoRevoke(), r.getRecurrenceMonths());
        }
        return r;
    }

    public AccessReview cancel(UUID reviewId) {
        AccessReview r = load(reviewId);
        r.cancel();
        audit.record(AuditEntry.of("governance.review_cancelled", "access_review", reviewId).build());
        return r;
    }

    public void completeOverdue() {
        for (AccessReview r : reviews.findOverdue(Instant.now())) {
            complete(r.getId());
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Long> summary(UUID reviewId) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (AccessReviewItem.Decision d : AccessReviewItem.Decision.values()) {
            m.put(d.name(), items.countByReviewIdAndDecision(reviewId, d));
        }
        return m;
    }

    @Transactional(readOnly = true)
    public List<AccessReview> campaigns() {
        return reviews.findAll(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC,
                "createdAt"));
    }

    @Transactional(readOnly = true)
    public AccessReview get(UUID id) {
        return load(id);
    }

    @Transactional(readOnly = true)
    public List<AccessReviewItem> itemsOf(UUID reviewId) {
        return items.findByReviewId(reviewId);
    }

    @Transactional(readOnly = true)
    public Page<AccessReviewItem> myPending(Pageable pageable) {
        return items.findByReviewerIdAndDecision(Actors.requireIdentity(), AccessReviewItem.Decision.PENDING, pageable);
    }

    /** Compliance evidence: every decision with reviewer, time and comment. */
    @Transactional(readOnly = true)
    public void evidenceCsv(UUID reviewId, Writer out) throws IOException {
        AccessReview r = load(reviewId);
        out.write(Csv.row(List.of("campaign", "campaign_status", "identity_id", "identity", "role", "privileged",
                "reviewer_id", "decision", "comment", "decided_at", "decided_by")));
        Map<UUID, IdentitySummary> people = new HashMap<>();
        List<AccessReviewItem> list = items.findByReviewId(reviewId);
        identities.findAll(list.stream().map(AccessReviewItem::getIdentityId).distinct().toList())
                .forEach(i -> people.put(i.id(), i));
        for (AccessReviewItem i : list) {
            IdentitySummary p = people.get(i.getIdentityId());
            out.write(Csv.row(java.util.Arrays.asList(r.getName(), r.getStatus(), i.getIdentityId(),
                    p == null ? "" : p.displayName(), i.getRoleName(), i.isPrivileged(), i.getReviewerId(),
                    i.getDecision(), i.getComment(), i.getDecidedAt(), i.getDecidedBy())));
        }
    }

    // ------------------------------------------------------------------ detective controls

    public int scanFindings() {
        UUID tenantId = TenantContext.require();
        int dormantDays = tenants.require(tenantId).policy().dormantAfterDays();
        int opened = 0;
        java.util.Set<String> stillDormant = new java.util.HashSet<>();
        for (IdentitySummary i : identities.dormantSince(Instant.now().minus(dormantDays, ChronoUnit.DAYS))) {
            stillDormant.add(i.id().toString());
            opened += upsert(Finding.Type.DORMANT_ACCOUNT, i.id(), i.id().toString(), i.privileged() ? "HIGH" : "MEDIUM",
                    "No sign-in for more than " + dormantDays + " days: " + i.displayName(),
                    Map.of("lastAuthenticatedAt", String.valueOf(i.lastAuthenticatedAt())));
        }
        autoResolve(Finding.Type.DORMANT_ACCOUNT, stillDormant);
        java.util.Set<String> sodRefs = new java.util.HashSet<>();
        for (Map.Entry<UUID, List<AuthorizationService.SodViolation>> e : sodScan().entrySet()) {
            for (AuthorizationService.SodViolation v : e.getValue()) {
                if (v.exceptionInPlace()) {
                    continue;
                }
                String ref = e.getKey() + ":" + v.ruleId();
                sodRefs.add(ref);
                opened += upsert(Finding.Type.SOD_CONFLICT, e.getKey(), ref, v.severity(),
                        "Separation-of-duties conflict: " + v.ruleName(), Map.of("ruleId", v.ruleId().toString()));
            }
        }
        autoResolve(Finding.Type.SOD_CONFLICT, sodRefs);
        return opened;
    }

    private Map<UUID, List<AuthorizationService.SodViolation>> sodScan() {
        Map<UUID, List<AuthorizationService.SodViolation>> out = new HashMap<>();
        java.util.Set<UUID> checked = new java.util.HashSet<>();
        Map<UUID, List<UUID>> held = new HashMap<>();
        authorization.allActiveAssignments().forEach(a -> held.computeIfAbsent(a.identityId(),
                k -> new ArrayList<>()).add(a.roleId()));
        held.forEach((identityId, roles) -> {
            if (roles.size() >= 2 && checked.add(identityId)) {
                List<AuthorizationService.SodViolation> v = authorization.checkSod(identityId, roles);
                if (!v.isEmpty()) {
                    out.put(identityId, v);
                }
            }
        });
        return out;
    }

    /** Recorded from provisioning reconciliation. */
    public void recordOrphan(String connectorName, String externalAccountId, String reason) {
        upsert(Finding.Type.ORPHAN_ACCOUNT, null, connectorName + ":" + externalAccountId, "HIGH",
                "Orphan account " + externalAccountId + " in " + connectorName, Map.of("reason", reason));
    }

    private int upsert(Finding.Type type, UUID identityId, String ref, String severity, String summary,
                       Map<String, Object> details) {
        Optional<Finding> existing = findings.findByTypeAndReferenceAndStatus(type, ref, Finding.Status.OPEN);
        if (existing.isPresent()) {
            existing.get().seen();
            return 0;
        }
        Finding f = findings.save(new Finding(type, identityId, ref, severity, summary, details));
        events.publishEvent(new FindingOpened(TenantContext.require(), f.getId(), type.name(), severity, summary));
        return 1;
    }

    private void autoResolve(Finding.Type type, java.util.Set<String> stillPresent) {
        for (Finding f : findings.findByTypeAndStatus(type, Finding.Status.OPEN)) {
            if (!stillPresent.contains(f.getReference())) {
                f.close(Finding.Status.RESOLVED, "condition no longer present", Actors.SYSTEM);
            }
        }
    }

    @Transactional(readOnly = true)
    public Page<Finding> findings(Finding.Status status, Pageable pageable) {
        return status == null ? findings.findAll(pageable) : findings.findByStatus(status, pageable);
    }

    public Finding resolveFinding(UUID id, Finding.Status status, String resolution) {
        if (status == Finding.Status.OPEN) {
            throw ApiException.badRequest("invalid_status", "Use RESOLVED or RISK_ACCEPTED");
        }
        Finding f = findings.findById(id).orElseThrow(() -> ApiException.notFound("Finding", id));
        f.close(status, resolution, Actors.requireIdentity());
        audit.record(AuditEntry.of("governance.finding_closed", "finding", id).subject(f.getIdentityId())
                .detail("status", status).reason(resolution).build());
        return f;
    }

    private void requireActive(UUID identityId) {
        if (identities.find(identityId).filter(i -> i.status() == LifecycleStatus.ACTIVE).isEmpty()) {
            throw ApiException.badRequest("invalid_reviewer", "Reviewer must be an active identity");
        }
    }

    private AccessReview load(UUID id) {
        return reviews.findById(id).orElseThrow(() -> ApiException.notFound("Access review", id));
    }
}
