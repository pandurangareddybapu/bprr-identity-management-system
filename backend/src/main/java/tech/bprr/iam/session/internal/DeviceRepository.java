package tech.bprr.iam.session.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface DeviceRepository extends JpaRepository<Device, UUID> {

    List<Device> findByIdentityIdOrderByLastSeenAtDesc(UUID identityId);

    Optional<Device> findByIdentityIdAndDeviceKeyHash(UUID identityId, String hash);
}
