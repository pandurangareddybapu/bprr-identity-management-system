package tech.bprr.iam.notification.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    static final int MAX_ATTEMPTS = 6;

    private final NotificationRepository notifications;
    private final TemplateRenderer renderer;
    private final IdentityDirectory identities;
    private final Providers.EmailProvider email;
    private final Providers.SmsProvider sms;
    private final JdbcTemplate jdbc;
    private final String portalUrl;

    NotificationService(NotificationRepository notifications, TemplateRenderer renderer, IdentityDirectory identities,
                        Providers.EmailProvider email, Providers.SmsProvider sms, JdbcTemplate jdbc,
                        @Value("${iam.keycloak.portal-base-url:}") String portalUrl) {
        this.notifications = notifications;
        this.renderer = renderer;
        this.identities = identities;
        this.email = email;
        this.sms = sms;
        this.jdbc = jdbc;
        this.portalUrl = portalUrl == null ? "" : portalUrl.replaceAll("/+$", "");
    }

    /** Queues a templated notification on each channel the recipient can receive. Idempotent per dedupe key. */
    public void notify(Collection<UUID> recipients, String templateKey, Map<String, Object> vars, String path,
                       String dedupeKey, Notification.Channel... channels) {
        for (UUID r : recipients) {
            identities.find(r).ifPresent(identity -> {
                for (Notification.Channel ch : channels) {
                    if (ch == Notification.Channel.EMAIL && identity.email() == null
                            || ch == Notification.Channel.SMS && identity.phone() == null) {
                        continue;
                    }
                    queue(identity, templateKey, vars, path, dedupeKey == null ? null : dedupeKey + ":" + r, ch);
                }
            });
        }
    }

    private void queue(IdentitySummary identity, String key, Map<String, Object> vars, String path, String dedupe,
                       Notification.Channel ch) {
        Map<String, Object> all = new java.util.HashMap<>(vars);
        all.put("recipientName", identity.displayName());
        String link = path == null ? portalUrl : portalUrl + path;
        all.put("link", link);
        renderer.render(TenantContext.require(), key, identity.locale(), ch, all).ifPresentOrElse(rendered -> {
            int n = jdbc.update("""
                    INSERT INTO notification.notification (id, tenant_id, recipient_id, channel, template_key, subject,
                        body, link, status, attempts, next_attempt_at, dedupe_key, version, created_at, updated_at)
                    VALUES (?,?,?,?,?,?,?,?,?,0,now(),?,0,now(),now())
                    ON CONFLICT (tenant_id, dedupe_key, channel) WHERE dedupe_key IS NOT NULL DO NOTHING""",
                    tech.bprr.iam.shared.Ids.newId(), TenantContext.require(), identity.id(), ch.name(), key,
                    rendered.subject(), rendered.body(), link,
                    ch == Notification.Channel.IN_APP ? "DELIVERED" : "PENDING", dedupe);
            if (n == 0) {
                log.debug("Duplicate notification {} suppressed", dedupe);
            }
        }, () -> log.debug("No {} template for {}", ch, key));
    }

    // ------------------------------------------------------------------ delivery

    record Due(UUID id, UUID tenantId) {
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public List<Due> claimDue(int max) {
        return jdbc.query("""
                UPDATE notification.notification SET attempts = attempts + 1, next_attempt_at = now() + interval '10 minutes',
                    updated_at = now(), version = version + 1
                WHERE id IN (SELECT id FROM notification.notification WHERE status = 'PENDING' AND next_attempt_at <= now()
                             ORDER BY next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING id, tenant_id""", (rs, i) -> new Due(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                max);
    }

    public void deliver(UUID id) {
        Notification n = notifications.findById(id).orElseThrow();
        IdentitySummary to = identities.find(n.getRecipientId()).orElse(null);
        try {
            if (to == null) {
                throw new Providers.DeliveryException("Recipient no longer exists", false);
            }
            String providerId = switch (n.getChannel()) {
                case EMAIL -> email.send(to.email(), n.getSubject(), n.getBody());
                case SMS -> sms.send(to.phone(), n.getBody());
                case IN_APP -> null;
            };
            jdbc.update("""
                    UPDATE notification.notification SET status = 'SENT', sent_at = now(), provider_message_id = ?,
                        last_error = NULL WHERE id = ?""", providerId, id);
        } catch (Providers.DeliveryException e) {
            boolean dead = !e.retryable || n.getAttempts() >= MAX_ATTEMPTS;
            long backoff = Math.min(3600, (long) Math.pow(2, n.getAttempts()) * 30);
            jdbc.update("""
                    UPDATE notification.notification SET status = ?, last_error = ?, next_attempt_at = ? WHERE id = ?""",
                    dead ? "DEAD" : "PENDING", e.getMessage(), Timestamp.from(Instant.now().plus(
                            Duration.ofSeconds(backoff))), id);
        }
    }

    // ------------------------------------------------------------------ in-app

    @Transactional(readOnly = true)
    public Page<Notification> inApp(UUID recipient, Pageable p) {
        return notifications.findByRecipientIdAndChannel(recipient, Notification.Channel.IN_APP, p);
    }

    @Transactional(readOnly = true)
    public long unread(UUID recipient) {
        return notifications.countByRecipientIdAndChannelAndReadAtIsNull(recipient, Notification.Channel.IN_APP);
    }

    public void markRead(UUID recipient, UUID id) {
        notifications.findById(id).filter(n -> n.getRecipientId().equals(recipient))
                .orElseThrow(() -> ApiException.notFound("Notification", id)).markRead();
    }

    @Transactional(readOnly = true)
    public Page<Notification> deliveries(Notification.Status status, Pageable p) {
        return status == null ? notifications.findAll(p) : notifications.findByStatus(status, p);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> templates() {
        return jdbc.queryForList("""
                SELECT id, tenant_id IS NOT NULL AS tenant_override, template_key, locale, channel, subject, body
                FROM notification.template WHERE tenant_id = ? OR tenant_id IS NULL ORDER BY template_key, channel, locale""",
                TenantContext.require());
    }

    public void overrideTemplate(String key, String locale, Notification.Channel channel, String subject, String body) {
        if (!key.matches("^[a-z_.]{3,64}$") || !locale.matches("^[a-z]{2}(-[A-Z]{2})?$")) {
            throw ApiException.badRequest("invalid_template", "Invalid template key or locale");
        }
        if (body == null || body.isBlank() || body.length() > 20_000) {
            throw ApiException.badRequest("invalid_template", "Template body is required (max 20000 chars)");
        }
        jdbc.update("""
                INSERT INTO notification.template (id, tenant_id, template_key, locale, channel, subject, body, version,
                    created_at, updated_at) VALUES (?,?,?,?,?,?,?,0,now(),now())
                ON CONFLICT (COALESCE(tenant_id, '00000000-0000-0000-0000-000000000000'::uuid), template_key, locale, channel)
                DO UPDATE SET subject = excluded.subject, body = excluded.body, updated_at = now(),
                    version = notification.template.version + 1""",
                tech.bprr.iam.shared.Ids.newId(), TenantContext.require(), key, locale, channel.name(), subject, body);
    }
}
