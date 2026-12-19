package tech.bprr.iam.authorization.internal;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService.EffectiveAccess;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.integration.opa.PolicyEngine;
import tech.bprr.iam.integration.opa.PolicyEngine.PolicyDecision;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.RiskLevelProvider;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;
import tech.bprr.iam.shared.tenant.TenantContext;

/**
 * Policy decision point: RBAC (server-side permission check, including delegated org-unit scopes) combined with
 * ABAC conditions evaluated by OPA against the tenant's active, versioned policy parameters.
 */
@Service
@Transactional
public class PolicyService {

    public static final String ABAC_POLICY = "abac";
    static final Map<String, Object> DEFAULT_POLICY = Map.of(
            "requireMfaForPrivileged", true,
            "denyAboveRiskLevel", "HIGH",
            "stepUpAboveRiskLevel", "MEDIUM",
            "allowedNetworks", List.of(),
            "businessHours", Map.of("enabled", false, "start", 7, "end", 20, "timezone", "UTC"));

    public record DecisionRequest(UUID subjectId, String action, String resourceType, String resourceId,
                                  UUID resourceOrgUnitId, Map<String, Object> resourceAttributes,
                                  Map<String, Object> context) {
    }

    public record Decision(boolean allow, String reason, List<String> obligations, Map<String, Object> explanation) {
    }

    private final PolicyDocumentRepository documents;
    private final AssignmentService access;
    private final IdentityDirectory identities;
    private final SubjectAttributesProvider subjectAttributes;
    private final PolicyEngine opa;
    private final AuditLog audit;
    private final RiskLevelProvider risk;

    PolicyService(PolicyDocumentRepository documents, AssignmentService access, IdentityDirectory identities,
                  SubjectAttributesProvider subjectAttributes, PolicyEngine opa, AuditLog audit,
                  RiskLevelProvider risk) {
        this.documents = documents;
        this.access = access;
        this.identities = identities;
        this.subjectAttributes = subjectAttributes;
        this.opa = opa;
        this.audit = audit;
        this.risk = risk;
    }

    // ---------------------------------------------------------------- versioned policy documents

    @Transactional(readOnly = true)
    public List<PolicyDocument> versions(String name) {
        return documents.findByNameOrderByDocVersionDesc(name);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> activeParameters() {
        return documents.findByNameAndStatus(ABAC_POLICY, PolicyDocument.Status.ACTIVE)
                .map(PolicyDocument::getContent).orElse(DEFAULT_POLICY);
    }

    public PolicyDocument createDraft(Map<String, Object> content, String note) {
        validate(content);
        int next = documents.maxVersion(ABAC_POLICY) + 1;
        PolicyDocument d = documents.save(new PolicyDocument(ABAC_POLICY, next, content, note));
        audit.record(AuditEntry.of("authz.policy_draft_created", "policy_document", d.getId())
                .detail("version", next).reason(note).build());
        return d;
    }

    public PolicyDocument updateDraft(UUID id, Map<String, Object> content, String note) {
        validate(content);
        PolicyDocument d = documents.findById(id).orElseThrow(() -> ApiException.notFound("Policy", id));
        d.updateDraft(content, note);
        audit.record(AuditEntry.of("authz.policy_draft_updated", "policy_document", id).reason(note).build());
        return d;
    }

    public PolicyDocument activate(UUID id) {
        PolicyDocument d = documents.findById(id).orElseThrow(() -> ApiException.notFound("Policy", id));
        if (Actors.requireIdentity().equals(d.getCreatedBy())) {
            throw ApiException.rule("four_eyes", "A different administrator must activate a policy draft");
        }
        documents.findByNameAndStatus(d.getName(), PolicyDocument.Status.ACTIVE).ifPresent(current -> {
            current.retire();
            documents.flush();
        });
        d.activate(Actors.requireIdentity());
        audit.record(AuditEntry.of("authz.policy_activated", "policy_document", id).detail("version",
                d.getDocVersion()).build());
        return d;
    }

    /** Evaluates sample requests against a draft without activating it. */
    @Transactional(readOnly = true)
    public List<Decision> test(UUID draftId, List<DecisionRequest> samples) {
        PolicyDocument d = documents.findById(draftId).orElseThrow(() -> ApiException.notFound("Policy", draftId));
        return samples.stream().map(s -> decide(s, d.getContent(), false)).toList();
    }

    private static void validate(Map<String, Object> content) {
        Set<String> allowed = DEFAULT_POLICY.keySet();
        for (String k : content.keySet()) {
            if (!allowed.contains(k)) {
                throw ApiException.badRequest("invalid_policy", "Unknown policy parameter " + k + "; allowed: "
                        + allowed);
            }
        }
        Object level = content.get("denyAboveRiskLevel");
        if (level != null && !Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL", "NONE").contains(level.toString())) {
            throw ApiException.badRequest("invalid_policy", "Invalid risk level");
        }
    }

    // ---------------------------------------------------------------- decisions

    @Transactional(readOnly = true)
    public Decision decide(DecisionRequest r) {
        Decision d = decide(r, activeParameters(), true);
        return d;
    }

    private Decision decide(DecisionRequest r, Map<String, Object> policy, boolean auditDenials) {
        IdentitySummary subject = identities.find(r.subjectId()).orElse(null);
        Map<String, Object> explanation = new LinkedHashMap<>();
        if (subject == null) {
            return new Decision(false, "unknown_subject", List.of(), explanation);
        }
        EffectiveAccess ea = access.effectiveAccess(r.subjectId());
        String permission = r.resourceType() + ":" + r.action();
        boolean rbac = ea.permissions().contains(permission);
        String grantedVia = rbac ? "tenant-wide role" : null;
        if (!rbac && ea.scopedPermissions().containsKey(permission) && r.resourceOrgUnitId() != null) {
            Set<UUID> scopes = ea.scopedPermissions().get(permission);
            // org unit path of the resource is resolved by the caller-supplied org unit; ancestors come from the
            // subject attributes provider using an identity in that unit when the resource is an identity.
            List<UUID> path = r.resourceType().equals("identity") && r.resourceId() != null
                    ? subjectAttributes.orgUnitPathOf(UUID.fromString(r.resourceId())) : List.of(r.resourceOrgUnitId());
            rbac = path.stream().anyMatch(scopes::contains);
            grantedVia = rbac ? "delegated org-unit scope" : null;
        }
        explanation.put("permission", permission);
        explanation.put("rbac", rbac);
        explanation.put("grantedVia", grantedVia);
        if (!rbac) {
            Decision d = new Decision(false, "missing_permission", List.of(), explanation);
            if (auditDenials) {
                auditDecision(r, d);
            }
            return d;
        }
        Map<String, Object> context = new HashMap<>(r.context() == null ? Map.of() : r.context());
        context.putIfAbsent("time", Instant.now().toString());
        context.put("riskLevel", risk.levelOf(subject.id()));
        Actors.current().filter(a -> subject.id().equals(a.identityId())).ifPresent(a -> {
            context.putIfAbsent("mfa", a.strongAuthentication());
            tech.bprr.iam.shared.web.RequestMetadata.current().ifPresent(m -> context.putIfAbsent("ip", m.clientIp()));
        });
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("subject", Map.of("id", subject.id().toString(), "type", subject.type().name(), "status",
                subject.status().name(), "privileged", ea.privileged(), "tenant", TenantContext.require().toString()));
        input.put("action", r.action());
        input.put("resource", Map.of("type", r.resourceType(), "id", r.resourceId() == null ? "" : r.resourceId(),
                "tenant", TenantContext.require().toString(),
                "attributes", r.resourceAttributes() == null ? Map.of() : r.resourceAttributes()));
        input.put("context", context);
        input.put("policy", policy);
        input.put("hour", hourIn(policy));
        PolicyDecision pd = opa.evaluate(input);
        explanation.put("abacReasons", pd.reasons());
        Decision d = new Decision(pd.allow(), pd.allow() ? "allowed" : pd.reasons().isEmpty() ? "policy_denied"
                : pd.reasons().getFirst(), pd.obligations(), explanation);
        if (auditDenials && !d.allow()) {
            auditDecision(r, d);
        }
        return d;
    }

    @SuppressWarnings("unchecked")
    private static int hourIn(Map<String, Object> policy) {
        Object bh = policy.get("businessHours");
        String tz = bh instanceof Map<?, ?> m && m.get("timezone") != null ? m.get("timezone").toString() : "UTC";
        return ZonedDateTime.now(ZoneId.of(tz)).getHour();
    }

    private void auditDecision(DecisionRequest r, Decision d) {
        audit.recordIndependently(TenantContext.require(), AuditEntry.of("authz.decision_denied", r.resourceType(),
                r.resourceId()).subject(r.subjectId()).outcome(AuditEntry.Outcome.DENIED).reason(d.reason())
                .detail("action", r.action()).build());
    }
}
