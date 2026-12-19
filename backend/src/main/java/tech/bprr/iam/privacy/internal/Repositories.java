package tech.bprr.iam.privacy.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface PurposeRepository extends JpaRepository<ConsentPurpose, UUID> {

    List<ConsentPurpose> findByActiveTrueOrderByKey();

    Optional<ConsentPurpose> findByKeyAndActiveTrue(String key);

    Optional<ConsentPurpose> findTopByKeyOrderByPurposeVersionDesc(String key);
}

interface DsrRepository extends JpaRepository<DataSubjectRequest, UUID> {

    List<DataSubjectRequest> findByIdentityIdOrderByCreatedAtDesc(UUID identityId);

    Page<DataSubjectRequest> findByStatus(DataSubjectRequest.Status status, Pageable pageable);
}
