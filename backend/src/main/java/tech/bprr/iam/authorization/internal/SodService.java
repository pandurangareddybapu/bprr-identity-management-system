package tech.bprr.iam.authorization.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;

@Service
@Transactional
public class SodService {

    private final SodRuleRepository rules;
    private final SodExceptionRepository exceptions;
    private final RoleRepository roles;
    private final AuditLog audit;

    SodService(SodRuleRepository rules, SodExceptionRepository exceptions, RoleRepository roles, AuditLog audit) {
        this.rules = rules;
        this.exceptions = exceptions;
        this.roles = roles;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<SodRule> list() {
        return rules.findAll();
    }

    public SodRule create(String name, String description, UUID roleA, UUID roleB, String severity,
                          boolean mitigationAllowed) {
        if (rules.existsByName(name)) {
            throw ApiException.conflict("rule_exists", "Rule name already in use");
        }
        if (!roles.existsById(roleA) || !roles.existsById(roleB)) {
            throw ApiException.badRequest("unknown_role", "Both roles must exist");
        }
        SodRule rule = rules.save(new SodRule(name, description, roleA, roleB, severity, mitigationAllowed));
        audit.record(AuditEntry.of("authz.sod_rule_created", "sod_rule", rule.getId()).detail("name", name)
                .detail("roleA", roleA).detail("roleB", roleB).detail("severity", severity).build());
        return rule;
    }

    public SodRule setActive(UUID id, boolean active) {
        SodRule rule = rules.findById(id).orElseThrow(() -> ApiException.notFound("SoD rule", id));
        rule.setActive(active);
        audit.record(AuditEntry.of(active ? "authz.sod_rule_enabled" : "authz.sod_rule_disabled", "sod_rule", id)
                .build());
        return rule;
    }

    public SodException grantException(UUID identityId, UUID ruleId, String justification, Instant expiresAt) {
        SodRule rule = rules.findById(ruleId).orElseThrow(() -> ApiException.notFound("SoD rule", ruleId));
        if (!rule.isMitigationAllowed()) {
            throw ApiException.rule("mitigation_not_allowed", "This rule does not allow exceptions");
        }
        if (expiresAt == null || expiresAt.isBefore(Instant.now()) || expiresAt.isAfter(Instant.now()
                .plus(java.time.Duration.ofDays(366)))) {
            throw ApiException.badRequest("invalid_expiry", "Exceptions must expire within one year");
        }
        UUID approver = Actors.requireIdentity();
        if (approver.equals(identityId)) {
            throw ApiException.rule("self_approval", "You cannot approve an exception for yourself");
        }
        SodException e = exceptions.save(new SodException(identityId, ruleId, justification, approver, expiresAt));
        audit.record(AuditEntry.of("authz.sod_exception_granted", "sod_exception", e.getId()).subject(identityId)
                .detail("rule", rule.getName()).detail("expiresAt", expiresAt).reason(justification).build());
        return e;
    }
}
