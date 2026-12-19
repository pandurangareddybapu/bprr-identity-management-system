package tech.bprr.iam.notification.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.notification.internal.Notification;
import tech.bprr.iam.notification.internal.NotificationService;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1")
class NotificationController {

    record NotificationResponse(UUID id, String channel, String templateKey, String subject, String body, String link,
                                String status, int attempts, String lastError, Instant createdAt, Instant sentAt,
                                Instant readAt) {
        static NotificationResponse of(Notification n) {
            return new NotificationResponse(n.getId(), n.getChannel().name(), n.getTemplateKey(), n.getSubject(),
                    n.getBody(), n.getLink(), n.getStatus().name(), n.getAttempts(), n.getLastError(),
                    n.getCreatedAt(), n.getSentAt(), n.getReadAt());
        }
    }

    record TemplateRequest(@NotBlank String locale, @NotNull Notification.Channel channel, String subject,
                           @NotBlank String body) {
    }

    private final NotificationService service;

    NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping("/me/notifications")
    PageResponse<NotificationResponse> mine(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(service.inApp(Actors.requireIdentity(), Pagination.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt"))), NotificationResponse::of);
    }

    @GetMapping("/me/notifications/unread-count")
    Map<String, Long> unread() {
        return Map.of("unread", service.unread(Actors.requireIdentity()));
    }

    @PostMapping("/me/notifications/{id}/read")
    void read(@PathVariable UUID id) {
        service.markRead(Actors.requireIdentity(), id);
    }

    @GetMapping("/notifications/deliveries")
    @PreAuthorize("hasAuthority('notification:manage')")
    PageResponse<NotificationResponse> deliveries(@RequestParam(required = false) Notification.Status status,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(service.deliveries(status, Pagination.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt"))), NotificationResponse::of);
    }

    @GetMapping("/notifications/templates")
    @PreAuthorize("hasAuthority('notification:manage')")
    List<Map<String, Object>> templates() {
        return service.templates();
    }

    @PutMapping("/notifications/templates/{key}")
    @PreAuthorize("hasAuthority('notification:manage')")
    void override(@PathVariable String key, @Valid @RequestBody TemplateRequest r) {
        service.overrideTemplate(key, r.locale(), r.channel(), r.subject(), r.body());
    }
}
