package tech.bprr.iam.accessrequest.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface AccessRequestRepository extends JpaRepository<AccessRequest, UUID> {

    Page<AccessRequest> findByRequesterIdOrSubjectIdentityId(UUID requesterId, UUID subjectId, Pageable pageable);

    Page<AccessRequest> findByStatus(AccessRequest.Status status, Pageable pageable);

    Optional<AccessRequest> findByApprovalProcessId(UUID processId);
}

interface AccessRequestItemRepository extends JpaRepository<AccessRequestItem, UUID> {

    List<AccessRequestItem> findByRequestId(UUID requestId);

    List<AccessRequestItem> findByRequestIdIn(List<UUID> requestIds);
}
