package tech.bprr.iam.provisioning.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface ConnectorRepository extends JpaRepository<Connector, UUID> {

    List<Connector> findByApplicationIdAndEnabledTrue(UUID applicationId);

    List<Connector> findByEnabledTrue();

    boolean existsByName(String name);
}

interface AccountRepository extends JpaRepository<ProvisionedAccount, UUID> {

    Optional<ProvisionedAccount> findByConnectorIdAndIdentityId(UUID connectorId, UUID identityId);

    Optional<ProvisionedAccount> findByConnectorIdAndExternalId(UUID connectorId, String externalId);

    List<ProvisionedAccount> findByIdentityId(UUID identityId);

    List<ProvisionedAccount> findByConnectorId(UUID connectorId);
}

interface JobRepository extends JpaRepository<ProvisioningJob, UUID> {

    Page<ProvisioningJob> findByStatus(ProvisioningJob.Status status, Pageable pageable);

    Page<ProvisioningJob> findByIdentityId(UUID identityId, Pageable pageable);

    Page<ProvisioningJob> findByConnectorId(UUID connectorId, Pageable pageable);

    long countByStatus(ProvisioningJob.Status status);
}
