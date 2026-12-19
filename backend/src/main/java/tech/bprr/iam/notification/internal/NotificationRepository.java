package tech.bprr.iam.notification.internal;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Page<Notification> findByRecipientIdAndChannel(UUID recipientId, Notification.Channel channel, Pageable p);

    long countByRecipientIdAndChannelAndReadAtIsNull(UUID recipientId, Notification.Channel channel);

    Page<Notification> findByStatus(Notification.Status status, Pageable p);
}
