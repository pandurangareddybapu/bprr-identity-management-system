package tech.bprr.iam.authorization.internal;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.application.ApplicationEvents.ApplicationDecommissioned;
import tech.bprr.iam.application.ApplicationEvents.EntitlementDeactivated;
import tech.bprr.iam.identity.IdentityEvents.IdentityMerged;
import tech.bprr.iam.identity.IdentityEvents.IdentityStatusChanged;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/** Reacts to lifecycle events (leavers lose access) and expires time-bound assignments. */
@Component
class AuthorizationListeners {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationListeners.class);

    private final AssignmentService assignments;
    private final RoleRepository roles;
    private final TenantRegistry tenants;
    private final TransactionTemplate tx;

    AuthorizationListeners(AssignmentService assignments, RoleRepository roles, TenantRegistry tenants,
                           TransactionTemplate tx) {
        this.assignments = assignments;
        this.roles = roles;
        this.tenants = tenants;
        this.tx = tx;
    }

    @ApplicationModuleListener
    void on(IdentityStatusChanged e) {
        if (e.to() == LifecycleStatus.TERMINATED) {
            assignments.revokeAll(e.identityId(), "identity terminated");
        }
    }

    @ApplicationModuleListener
    void on(IdentityMerged e) {
        assignments.moveAssignments(e.mergedId(), e.survivorId());
    }

    @ApplicationModuleListener
    void on(ApplicationDecommissioned e) {
        for (Role role : roles.findByApplicationId(e.applicationId())) {
            assignments.activeAssignmentsForRoles(java.util.List.of(role.getId()))
                    .forEach(a -> assignments.revoke(a.id(), "application decommissioned", null));
            if (role.getStatus() == Role.Status.ACTIVE && !role.isSystem()) {
                role.retire();
            }
        }
    }

    @ApplicationModuleListener
    void on(EntitlementDeactivated e) {
        roles.findByApplicationId(e.applicationId()).forEach(r -> r.getEntitlementIds().remove(e.entitlementId()));
    }

    @Scheduled(fixedDelayString = "${iam.jobs.assignment-expiry-interval:PT1M}")
    void expireAssignments() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            Integer n = TenantContext.callAs(tenantId, () -> tx.execute(s -> assignments.expireDue()));
            if (n != null && n > 0) {
                log.info("Expired {} time-bound role assignments in tenant {}", n, tenantId);
            }
        }
    }
}
