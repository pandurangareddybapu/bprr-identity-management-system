package tech.bprr.iam.notification.internal;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Delivery providers. Email uses any SMTP relay; SMS uses a configurable HTTP gateway (e.g. self-hosted Jasmin). */
final class Providers {

    private Providers() {
    }

    static class DeliveryException extends RuntimeException {
        final boolean retryable;

        DeliveryException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }
    }

    interface SmsProvider {
        String send(String phone, String text);
    }

    @Component
    static class EmailProvider {
        private final JavaMailSender mail;
        private final String from;

        EmailProvider(JavaMailSender mail, @Value("${iam.notifications.from-address}") String from) {
            this.mail = mail;
            this.from = from;
        }

        String send(String to, String subject, String html) {
            try {
                MimeMessage msg = mail.createMimeMessage();
                MimeMessageHelper h = new MimeMessageHelper(msg, false, "UTF-8");
                h.setFrom(from);
                h.setTo(to);
                h.setSubject(subject == null ? "BPRR notification" : subject);
                h.setText(html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim(), html);
                mail.send(msg);
                return msg.getMessageID();
            } catch (MessagingException | MailException e) {
                throw new DeliveryException("SMTP delivery failed: " + e.getMessage(), true);
            }
        }
    }

    /** POSTs {"to","text"} with a bearer token to a configured gateway URL. */
    @Component
    static class WebhookSmsProvider implements SmsProvider {
        private final RestClient http;
        private final boolean configured;

        WebhookSmsProvider(RestClient.Builder builder, @Value("${iam.notifications.sms.webhook-url:}") String url,
                           @Value("${iam.notifications.sms.webhook-token:}") String token) {
            this.configured = url != null && !url.isBlank();
            SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
            rf.setConnectTimeout(Duration.ofSeconds(5));
            rf.setReadTimeout(Duration.ofSeconds(10));
            RestClient.Builder b = builder.clone().requestFactory(rf);
            if (configured) {
                b.baseUrl(url);
            }
            if (token != null && !token.isBlank()) {
                b.defaultHeader("Authorization", "Bearer " + token);
            }
            this.http = b.build();
        }

        @Override
        @SuppressWarnings("unchecked")
        public String send(String phone, String text) {
            if (!configured) {
                throw new DeliveryException("No SMS gateway configured (iam.notifications.sms.webhook-url)", false);
            }
            try {
                Map<String, Object> res = http.post().contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("to", phone, "text", text)).retrieve().body(Map.class);
                return res == null ? null : String.valueOf(res.getOrDefault("id", ""));
            } catch (RestClientException e) {
                throw new DeliveryException("SMS gateway error: " + e.getMessage(), true);
            }
        }
    }
}
