package tech.bprr.iam.privileged.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PrivilegedRequestRepository extends JpaRepository<PrivilegedRequest, UUID> {

    Page<PrivilegedRequest> findByRequesterId(UUID requesterId, Pageable pageable);

    Optional<PrivilegedRequest> findByAssignmentId(UUID assignmentId);

    List<PrivilegedRequest> findByPostReviewStatus(PrivilegedRequest.PostReview status);
}

interface SshKeyRepository extends JpaRepository<SshKey, UUID> {

    List<SshKey> findByIdentityIdOrderByCreatedAtDesc(UUID identityId);

    boolean existsByFingerprint(String fingerprint);

    @Query("select k from SshKey k where k.status = 'ACTIVE' and k.expiresAt < :now")
    List<SshKey> findExpired(Instant now);
}
