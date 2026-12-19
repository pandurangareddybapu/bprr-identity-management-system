package tech.bprr.iam.provisioning.internal;

import java.util.Set;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleAssigned;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleDefinitionChanged;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleRevoked;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityEvents.IdentityMerged;
import tech.bprr.iam.identity.IdentityEvents.IdentityStatusChanged;
import tech.bprr.iam.identity.IdentityEvents.IdentityUpdated;

/** Translates lifecycle and access events into desired-state sync jobs. */
@Component
class ProvisioningTriggers {

    private final ProvisioningService service;
    private final AuthorizationService authorization;

    ProvisioningTriggers(ProvisioningService service, AuthorizationService authorization) {
        this.service = service;
        this.authorization = authorization;
    }

    @ApplicationModuleListener
    void on(RoleAssigned e) {
        if (!e.entitlementIds().isEmpty()) {
            service.requestSync(e.identityId(), service.applicationsOf(e.entitlementIds()), "role assigned");
        }
    }

    @ApplicationModuleListener
    void on(RoleRevoked e) {
        if (!e.entitlementIds().isEmpty()) {
            service.requestSync(e.identityId(), service.applicationsOf(e.entitlementIds()), "role revoked");
        }
    }

    @ApplicationModuleListener
    void on(RoleDefinitionChanged e) {
        Set<java.util.UUID> changed = new java.util.HashSet<>(e.addedEntitlements());
        changed.addAll(e.removedEntitlements());
        if (changed.isEmpty()) {
            return;
        }
        Set<java.util.UUID> apps = service.applicationsOf(changed);
        authorization.activeAssignmentsForRoles(java.util.List.of(e.roleId()))
                .forEach(a -> service.requestSync(a.identityId(), apps, "role definition changed"));
    }

    @ApplicationModuleListener
    void on(IdentityUpdated e) {
        service.requestSyncExisting(e.identityId(), "identity updated");
    }

    @ApplicationModuleListener
    void on(IdentityStatusChanged e) {
        service.requestSyncExisting(e.identityId(), "status " + e.to());
    }

    @ApplicationModuleListener
    void on(IdentityMerged e) {
        service.requestSyncExisting(e.mergedId(), "identity merged");
    }
}
