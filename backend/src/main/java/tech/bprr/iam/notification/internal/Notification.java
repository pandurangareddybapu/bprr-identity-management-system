package tech.bprr.iam.notification.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

@Entity
@Table(schema = "notification", name = "notification")
public class Notification extends TenantScopedEntity {

    public enum Channel { EMAIL, SMS, IN_APP }
    public enum Status { PENDING, SENT, DELIVERED, FAILED, DEAD, SKIPPED }

    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Channel channel;
    @Column(name = "template_key", nullable = false)
    private String templateKey;
    private String subject;
    @Column(nullable = false)
    private String body;
    private String link;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    private int attempts;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt = Instant.now();
    @Column(name = "provider_message_id")
    private String providerMessageId;
    @Column(name = "last_error")
    private String lastError;
    @Column(name = "read_at")
    private Instant readAt;
    @Column(name = "sent_at")
    private Instant sentAt;
    @Column(name = "dedupe_key")
    private String dedupeKey;

    protected Notification() {
    }

    Notification(UUID recipientId, Channel channel, String templateKey, String subject, String body, String link,
                 String dedupeKey) {
        this.recipientId = recipientId;
        this.channel = channel;
        this.templateKey = templateKey;
        this.subject = subject;
        this.body = body;
        this.link = link;
        this.dedupeKey = dedupeKey;
        this.status = channel == Channel.IN_APP ? Status.DELIVERED : Status.PENDING;
    }

    void markRead() {
        if (readAt == null) {
            readAt = Instant.now();
        }
    }

    public UUID getRecipientId() { return recipientId; }
    public Channel getChannel() { return channel; }
    public String getTemplateKey() { return templateKey; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public String getLink() { return link; }
    public Status getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public String getProviderMessageId() { return providerMessageId; }
    public String getLastError() { return lastError; }
    public Instant getReadAt() { return readAt; }
    public Instant getSentAt() { return sentAt; }
    public String getDedupeKey() { return dedupeKey; }
}
