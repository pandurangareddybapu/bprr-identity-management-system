package tech.bprr.iam.authorization.internal;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSummary;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;

/** Just-in-time self-activation of pre-approved eligible roles, bounded in duration and fully audited. */
@Service
@Transactional
public class JitService {

    private final JitEligibilityRepository eligibilities;
    private final RoleRepository roles;
    private final AssignmentService assignments;
    private final AuditLog audit;

    JitService(JitEligibilityRepository eligibilities, RoleRepository roles, AssignmentService assignments,
               AuditLog audit) {
        this.eligibilities = eligibilities;
        this.roles = roles;
        this.assignments = assignments;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<JitEligibility> eligibilitiesOf(UUID identityId) {
        return eligibilities.findByIdentityId(identityId);
    }

    public JitEligibility grantEligibility(UUID identityId, UUID roleId, int maxMinutes, Instant validUntil) {
        Role role = roles.findById(roleId).orElseThrow(() -> ApiException.notFound("Role", roleId));
        if (role.isPrivileged()) {
            throw ApiException.rule("privileged_role", "Privileged roles are elevated through privileged access"
                    + " requests with approval");
        }
        if (maxMinutes < 15 || maxMinutes > 1440) {
            throw ApiException.badRequest("invalid_duration", "maxMinutes must be between 15 and 1440");
        }
        JitEligibility e = eligibilities.findByIdentityIdAndRoleId(identityId, roleId).orElse(null);
        if (e != null) {
            eligibilities.delete(e);
            eligibilities.flush();
        }
        JitEligibility saved = eligibilities.save(new JitEligibility(identityId, roleId, maxMinutes, validUntil));
        audit.record(AuditEntry.of("authz.jit_eligibility_granted", "jit_eligibility", saved.getId())
                .subject(identityId).detail("roleId", roleId).detail("maxMinutes", maxMinutes).build());
        return saved;
    }

    public void removeEligibility(UUID id) {
        JitEligibility e = eligibilities.findById(id).orElseThrow(() -> ApiException.notFound("Eligibility", id));
        eligibilities.delete(e);
        audit.record(AuditEntry.of("authz.jit_eligibility_removed", "jit_eligibility", id).subject(e.getIdentityId())
                .build());
    }

    public AssignmentSummary activate(UUID roleId, int minutes, String justification) {
        UUID me = Actors.requireIdentity();
        JitEligibility e = eligibilities.findByIdentityIdAndRoleId(me, roleId).filter(JitEligibility::usable)
                .orElseThrow(() -> ApiException.forbidden("You are not eligible to activate this role"));
        if (minutes <= 0 || minutes > e.getMaxDurationMinutes()) {
            throw ApiException.badRequest("invalid_duration", "Duration must be 1-" + e.getMaxDurationMinutes()
                    + " minutes");
        }
        return assignments.assign(new AssignCommand(me, roleId, null, Instant.now().plus(minutes, ChronoUnit.MINUTES),
                AssignmentSource.JIT, e.getId().toString(), null, justification, false));
    }
}
