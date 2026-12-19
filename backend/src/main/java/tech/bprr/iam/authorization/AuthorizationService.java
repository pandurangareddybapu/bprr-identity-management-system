package tech.bprr.iam.authorization;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Module API of authorization for the current tenant. */
public interface AuthorizationService {

    EffectiveAccess effectiveAccess(UUID identityId);

    Optional<RoleSummary> findRole(UUID roleId);

    List<RoleSummary> findRoles(Collection<UUID> roleIds);

    List<RoleSummary> listActiveRoles();

    AssignmentSummary assign(AssignCommand command);

    void revoke(UUID assignmentId, String reason, AssignmentSource source);

    void revokeAll(UUID identityId, String reason);

    /** Desired-state reconciliation of assignments owned by one source (e.g. BIRTHRIGHT rules). */
    void reconcile(UUID identityId, AssignmentSource source, Set<UUID> desiredRoleIds, String sourceRef);

    List<AssignmentSummary> activeAssignments(UUID identityId);

    List<AssignmentSummary> activeAssignmentsForRoles(Collection<UUID> roleIds);

    List<AssignmentSummary> activeAssignmentsForApplication(UUID applicationId);

    List<AssignmentSummary> activeAssignmentsPrivileged();

    List<AssignmentSummary> allActiveAssignments();

    Optional<AssignmentSummary> findAssignment(UUID assignmentId);

    List<SodViolation> checkSod(UUID identityId, Collection<UUID> candidateRoleIds);

    List<UUID> identitiesWithPermission(String permission);

    /** Entitlements currently granted to the identity through active role assignments. */
    Set<UUID> effectiveEntitlements(UUID identityId);

    enum AssignmentSource { MANUAL, ACCESS_REQUEST, BIRTHRIGHT, JIT, BREAK_GLASS, SCIM, SYSTEM, REVIEW }

    record AssignCommand(UUID identityId, UUID roleId, Instant validFrom, Instant validUntil,
                         AssignmentSource source, String sourceRef, UUID scopeOrgUnitId, String justification,
                         boolean allowMitigatedSod) {
    }

    record EffectiveAccess(UUID identityId, Set<String> permissions, Map<String, Set<UUID>> scopedPermissions,
                           Set<UUID> roleIds, boolean privileged) {
    }

    record RoleSummary(UUID id, String name, String type, UUID applicationId, UUID ownerIdentityId,
                       boolean requestable, boolean privileged, Integer maxAssignmentDays, String status,
                       Set<UUID> entitlementIds) {
    }

    record AssignmentSummary(UUID id, UUID identityId, UUID roleId, String roleName, Instant validFrom,
                             Instant validUntil, AssignmentSource source, String sourceRef, UUID scopeOrgUnitId,
                             String status, boolean privileged, UUID applicationId, Instant grantedAt,
                             UUID grantedBy) {
    }

    record SodViolation(UUID ruleId, String ruleName, String severity, UUID conflictingRoleId,
                        UUID candidateRoleId, boolean mitigationAllowed, boolean exceptionInPlace) {
        public boolean blocking() {
            return !exceptionInPlace && ("HIGH".equals(severity) || "CRITICAL".equals(severity));
        }
    }
}
