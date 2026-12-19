package tech.bprr.iam.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LifecycleStatusTest {

    @Test
    void enforcesStateMachine() {
        assertThat(LifecycleStatus.PENDING.canTransitionTo(LifecycleStatus.ACTIVE)).isTrue();
        assertThat(LifecycleStatus.ACTIVE.canTransitionTo(LifecycleStatus.LOCKED)).isTrue();
        assertThat(LifecycleStatus.LOCKED.canTransitionTo(LifecycleStatus.SUSPENDED)).isFalse();
        assertThat(LifecycleStatus.TERMINATED.canTransitionTo(LifecycleStatus.ACTIVE)).isFalse();
        assertThat(LifecycleStatus.TERMINATED.canTransitionTo(LifecycleStatus.PENDING)).isTrue();
        for (LifecycleStatus s : LifecycleStatus.values()) {
            assertThat(LifecycleStatus.MERGED.canTransitionTo(s)).isFalse();
        }
    }

    @Test
    void onlyActiveAndInvitedAccountsMayAuthenticate() {
        assertThat(LifecycleStatus.ACTIVE.accountEnabled()).isTrue();
        assertThat(LifecycleStatus.INVITED.accountEnabled()).isTrue();
        assertThat(LifecycleStatus.SUSPENDED.accountEnabled()).isFalse();
        assertThat(LifecycleStatus.LOCKED.accountEnabled()).isFalse();
    }
}
