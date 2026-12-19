package tech.bprr.iam.authorization.internal;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Role hierarchy traversal: a role inherits every permission and entitlement of the roles it inherits from. */
@Component
class RoleGraph {

    private final RoleRepository roles;

    RoleGraph(RoleRepository roles) {
        this.roles = roles;
    }

    /** Returns the given roles plus all transitively inherited roles (active ones only). */
    Map<UUID, Role> expand(Collection<UUID> roleIds) {
        Map<UUID, Role> result = new HashMap<>();
        Deque<UUID> queue = new ArrayDeque<>(roleIds);
        while (!queue.isEmpty()) {
            List<UUID> batch = queue.stream().filter(id -> !result.containsKey(id)).distinct().toList();
            queue.clear();
            if (batch.isEmpty()) {
                break;
            }
            for (Role r : roles.findByIdIn(batch)) {
                if (r.getStatus() != Role.Status.ACTIVE) {
                    continue;
                }
                result.put(r.getId(), r);
                r.getInheritsRoleIds().stream().filter(id -> !result.containsKey(id)).forEach(queue::add);
            }
        }
        return result;
    }

    /** True if adding {@code role -> inherits} would create a cycle. */
    boolean wouldCycle(UUID roleId, UUID inheritsRoleId) {
        return expandIds(Set.of(inheritsRoleId)).contains(roleId);
    }

    private Set<UUID> expandIds(Set<UUID> start) {
        Set<UUID> seen = new LinkedHashSet<>();
        Deque<UUID> queue = new ArrayDeque<>(start);
        while (!queue.isEmpty()) {
            UUID id = queue.poll();
            if (seen.add(id)) {
                roles.findById(id).ifPresent(r -> queue.addAll(r.getInheritsRoleIds()));
            }
        }
        return seen;
    }
}
