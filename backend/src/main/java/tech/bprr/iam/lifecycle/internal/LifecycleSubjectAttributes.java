package tech.bprr.iam.lifecycle.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.organization.OrganizationDirectory;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;

/** Supplies manager, sponsor and organisation context for identities to other modules. */
@Component
@Transactional(readOnly = true)
class LifecycleSubjectAttributes implements SubjectAttributesProvider {

    private final EmploymentRepository employments;
    private final IdentityDirectory identities;
    private final OrganizationDirectory organization;

    LifecycleSubjectAttributes(EmploymentRepository employments, IdentityDirectory identities,
                               OrganizationDirectory organization) {
        this.employments = employments;
        this.identities = identities;
        this.organization = organization;
    }

    @Override
    public Optional<UUID> managerOf(UUID identityId) {
        Optional<UUID> rel = identities.managerOf(identityId);
        if (rel.isPresent()) {
            return rel;
        }
        Optional<Employment> e = employments.findByIdentityId(identityId);
        if (e.isPresent() && e.get().getManagerIdentityId() != null) {
            return Optional.of(e.get().getManagerIdentityId());
        }
        return e.map(Employment::getOrgUnitId).flatMap(organization::managerOfUnit)
                .filter(m -> !m.equals(identityId));
    }

    @Override
    public Optional<UUID> sponsorOf(UUID identityId) {
        return employments.findByIdentityId(identityId).map(Employment::getSponsorIdentityId);
    }

    @Override
    public Optional<UUID> orgUnitOf(UUID identityId) {
        return employments.findByIdentityId(identityId).map(Employment::getOrgUnitId);
    }

    @Override
    public List<UUID> orgUnitPathOf(UUID identityId) {
        return orgUnitOf(identityId).map(organization::pathOf).orElse(List.of());
    }
}
