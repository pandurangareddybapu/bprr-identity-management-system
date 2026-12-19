package tech.bprr.iam.scim;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.RoleSummary;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;

/** Read helpers for SCIM listing. Only non-privileged roles are exposed as SCIM groups. */
@Component
@Transactional(readOnly = true)
class ScimQueries {

    private final IdentityDirectory identities;
    private final AuthorizationService authorization;

    ScimQueries(IdentityDirectory identities, AuthorizationService authorization) {
        this.identities = identities;
        this.authorization = authorization;
    }

    Page<IdentitySummary> page(int offset, int size) {
        List<UUID> ids = identities.activeIdentityIds();
        int from = Math.min(offset, ids.size());
        int to = Math.min(from + size, ids.size());
        List<IdentitySummary> content = identities.findAll(ids.subList(from, to));
        return new PageImpl<>(content, PageRequest.of(size == 0 ? 0 : from / Math.max(size, 1), Math.max(size, 1)),
                ids.size());
    }

    List<RoleSummary> scimRoles() {
        return authorization.listActiveRoles().stream()
                .filter(r -> !r.privileged() && "ACTIVE".equals(r.status()) && !"SYSTEM".equals(r.type())).toList();
    }

    RoleSummary scimRole(UUID id) {
        return authorization.findRole(id).filter(r -> !r.privileged() && "ACTIVE".equals(r.status())
                        && !"SYSTEM".equals(r.type()))
                .orElseThrow(() -> new ScimController.ScimError(HttpStatus.NOT_FOUND, null, "Group not found"));
    }
}
