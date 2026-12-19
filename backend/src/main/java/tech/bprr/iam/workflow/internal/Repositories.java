package tech.bprr.iam.workflow.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ProcessRepository extends JpaRepository<ApprovalProcess, UUID> {

    @Query("select p from ApprovalProcess p where p.status = 'PENDING' and p.expiresAt < :now")
    List<ApprovalProcess> findExpired(Instant now);

    Page<ApprovalProcess> findByRequesterId(UUID requesterId, Pageable pageable);
}

interface StageRepository extends JpaRepository<ApprovalStage, UUID> {

    List<ApprovalStage> findByProcessIdOrderByOrder(UUID processId);

    Optional<ApprovalStage> findByProcessIdAndOrder(UUID processId, int order);
}

interface TaskRepository extends JpaRepository<ApprovalTask, UUID> {

    Page<ApprovalTask> findByAssigneeIdAndStatus(UUID assigneeId, ApprovalTask.Status status, Pageable pageable);

    Page<ApprovalTask> findByAssigneeId(UUID assigneeId, Pageable pageable);

    List<ApprovalTask> findByProcessIdOrderByCreatedAt(UUID processId);

    List<ApprovalTask> findByStageIdAndStatus(UUID stageId, ApprovalTask.Status status);

    @Query("select t from ApprovalTask t where t.status = 'PENDING' and t.dueAt < :now")
    List<ApprovalTask> findOverdue(Instant now);

    long countByAssigneeIdAndStatus(UUID assigneeId, ApprovalTask.Status status);
}

interface DelegationRepository extends JpaRepository<Delegation, UUID> {

    List<Delegation> findByDelegatorIdOrderByValidFromDesc(UUID delegatorId);

    List<Delegation> findByDelegatorIdAndRevokedFalse(UUID delegatorId);
}
