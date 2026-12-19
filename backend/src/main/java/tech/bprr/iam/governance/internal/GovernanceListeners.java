package tech.bprr.iam.governance.internal;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tech.bprr.iam.provisioning.ProvisioningEvents.OrphanAccountDetected;

@Component
class GovernanceListeners {

    private final GovernanceService governance;

    GovernanceListeners(GovernanceService governance) {
        this.governance = governance;
    }

    @ApplicationModuleListener
    void on(OrphanAccountDetected e) {
        governance.recordOrphan(e.connectorName(), e.externalAccountId(), e.reason());
    }
}
