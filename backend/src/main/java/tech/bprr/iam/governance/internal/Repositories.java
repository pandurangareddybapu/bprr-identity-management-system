package tech.bprr.iam.governance.internal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ReviewRepository extends JpaRepository<AccessReview, UUID> {

    @Query("select r from AccessReview r where r.status = 'ACTIVE' and r.dueAt < :now")
    List<AccessReview> findOverdue(Instant now);
}

interface ReviewItemRepository extends JpaRepository<AccessReviewItem, UUID> {

    List<AccessReviewItem> findByReviewId(UUID reviewId);

    Page<AccessReviewItem> findByReviewerIdAndDecision(UUID reviewerId, AccessReviewItem.Decision decision,
                                                       Pageable pageable);

    List<AccessReviewItem> findByReviewIdAndDecision(UUID reviewId, AccessReviewItem.Decision decision);

    long countByReviewIdAndDecision(UUID reviewId, AccessReviewItem.Decision decision);
}

interface FindingRepository extends JpaRepository<Finding, UUID> {

    Optional<Finding> findByTypeAndReferenceAndStatus(Finding.Type type, String reference, Finding.Status status);

    List<Finding> findByTypeAndStatus(Finding.Type type, Finding.Status status);

    Page<Finding> findByStatus(Finding.Status status, Pageable pageable);
}
