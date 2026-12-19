package tech.bprr.iam.risk.internal;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface RiskAlertRepository extends JpaRepository<RiskAlert, UUID> {

    Page<RiskAlert> findByStatus(RiskAlert.Status status, Pageable pageable);

    boolean existsByIdentityIdAndTitleAndStatusAndCreatedAtAfter(UUID identityId, String title, RiskAlert.Status status,
                                                                 Instant after);
}
