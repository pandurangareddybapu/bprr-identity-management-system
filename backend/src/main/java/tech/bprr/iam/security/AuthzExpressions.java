package tech.bprr.iam.security;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.tenant.SubjectAttributesProvider;

/**
 * Method-security helpers referenced as {@code @authz} in {@code @PreAuthorize}. Implements delegated
 * administration: a permission granted with an org-unit scope applies to identities inside that unit subtree.
 */
@Component("authz")
class AuthzExpressions {

    private final SubjectAttributesProvider subjects;
    private final ApplicationDirectory applications;

    AuthzExpressions(SubjectAttributesProvider subjects, ApplicationDirectory applications) {
        this.subjects = subjects;
        this.applications = applications;
    }

    public boolean isSelf(UUID identityId) {
        return Actors.current().map(CurrentActor::identityId).filter(id -> id.equals(identityId)).isPresent();
    }

    public boolean canOnIdentity(String permission, UUID identityId) {
        CurrentActor actor = Actors.current().orElse(null);
        if (actor == null || actor.platformOperator()) {
            return false;
        }
        if (actor.has(permission)) {
            return true;
        }
        Set<UUID> scopes = actor.scopedPermissions().get(permission);
        if (scopes == null || scopes.isEmpty() || identityId == null) {
            return false;
        }
        List<UUID> path = subjects.orgUnitPathOf(identityId);
        return path.stream().anyMatch(scopes::contains);
    }

    public boolean ownsApplication(UUID applicationId) {
        UUID me = Actors.current().map(CurrentActor::identityId).orElse(null);
        return me != null && applications.find(applicationId).map(a -> me.equals(a.ownerIdentityId())).orElse(false);
    }
}
