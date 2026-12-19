package tech.bprr.iam.workflow;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module API: start and control approval processes for a business subject. */
public interface ApprovalWorkflow {

    UUID start(StartApproval command);

    void cancel(UUID processId, String reason);

    Optional<ProcessSummary> find(UUID processId);

    /**
     * @param subjectIdentityId identity that benefits from the approval; never allowed to approve
     * @param maxAge            process expires (auto-rejected) after this duration
     */
    record StartApproval(String subjectType, UUID subjectId, String title, UUID requesterId, UUID subjectIdentityId,
                         List<StageSpec> stages, Duration maxAge) {
    }

    record StageSpec(String name, List<UUID> approverIds, int minApprovals, int slaHours,
                     UUID escalationApproverId) {
    }

    record ProcessSummary(UUID id, String subjectType, UUID subjectId, String status, int currentStage,
                          int stageCount) {
    }
}
