package tech.bprr.iam.identity;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Identity lifecycle state machine. */
public enum LifecycleStatus {
    PENDING, INVITED, ACTIVE, SUSPENDED, LOCKED, DISABLED, TERMINATED, MERGED;

    private static final Map<LifecycleStatus, Set<LifecycleStatus>> TRANSITIONS = Map.of(
            PENDING, EnumSet.of(INVITED, ACTIVE, TERMINATED),
            INVITED, EnumSet.of(ACTIVE, SUSPENDED, DISABLED, TERMINATED),
            ACTIVE, EnumSet.of(SUSPENDED, LOCKED, DISABLED, TERMINATED),
            SUSPENDED, EnumSet.of(ACTIVE, DISABLED, TERMINATED),
            LOCKED, EnumSet.of(ACTIVE, DISABLED, TERMINATED),
            DISABLED, EnumSet.of(ACTIVE, TERMINATED),
            TERMINATED, EnumSet.of(PENDING),
            MERGED, EnumSet.noneOf(LifecycleStatus.class));

    public boolean canTransitionTo(LifecycleStatus target) {
        return TRANSITIONS.get(this).contains(target);
    }

    /** Whether the account may authenticate in Keycloak in this state. */
    public boolean accountEnabled() {
        return this == ACTIVE || this == INVITED;
    }
}
