package tech.bprr.iam.notification.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tech.bprr.iam.accessrequest.AccessRequestEvents.AccessRequestDecided;
import tech.bprr.iam.application.ApplicationEvents.ClientSecretRotationDue;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.governance.GovernanceEvents.FindingOpened;
import tech.bprr.iam.governance.GovernanceEvents.ReviewAssigned;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.lifecycle.LifecycleEvents.EngagementEndingSoon;
import tech.bprr.iam.notification.internal.Notification.Channel;
import tech.bprr.iam.privileged.PrivilegedEvents.ElevationActivated;
import tech.bprr.iam.provisioning.ProvisioningEvents.ProvisioningJobFailed;
import tech.bprr.iam.risk.RiskEvents.RiskAlertRaised;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalTaskAssigned;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalTaskReminder;

/** Maps domain events to notifications. Dedupe keys make redelivered events harmless. */
@Component
class NotificationRules {

    private final NotificationService notifications;
    private final AuthorizationService authorization;
    private final IdentityDirectory identities;

    NotificationRules(NotificationService notifications, AuthorizationService authorization,
                      IdentityDirectory identities) {
        this.notifications = notifications;
        this.authorization = authorization;
        this.identities = identities;
    }

    @ApplicationModuleListener
    void on(ApprovalTaskAssigned e) {
        notifications.notify(List.of(e.assigneeId()), "approval.assigned", Map.of("title", e.title(), "dueAt",
                e.dueAt()), "/approvals", "task:" + e.taskId(), Channel.EMAIL, Channel.IN_APP);
    }

    @ApplicationModuleListener
    void on(ApprovalTaskReminder e) {
        notifications.notify(List.of(e.assigneeId()), "approval.reminder", Map.of("title", e.title(), "dueAt",
                e.dueAt()), "/approvals", "reminder:" + e.taskId(), Channel.EMAIL);
    }

    @ApplicationModuleListener
    void on(AccessRequestDecided e) {
        List<UUID> to = e.requesterId().equals(e.subjectIdentityId()) ? List.of(e.requesterId())
                : List.of(e.requesterId(), e.subjectIdentityId());
        notifications.notify(to, "access_request.decided", Map.of("requestId", e.requestId(), "status", e.status(),
                "comment", e.comment() == null ? "" : e.comment()), "/access-requests/" + e.requestId(),
                "ar:" + e.requestId() + ":" + e.status(), Channel.EMAIL, Channel.IN_APP);
    }

    @ApplicationModuleListener
    void on(ReviewAssigned e) {
        notifications.notify(List.of(e.reviewerId()), "review.assigned", Map.of("name", e.name(), "items", e.items(),
                "dueAt", e.dueAt()), "/reviews", "review:" + e.reviewId(), Channel.EMAIL, Channel.IN_APP);
    }

    @ApplicationModuleListener
    void on(RiskAlertRaised e) {
        boolean urgent = "HIGH".equals(e.severity()) || "CRITICAL".equals(e.severity());
        Channel[] channels = "CRITICAL".equals(e.severity())
                ? new Channel[]{Channel.EMAIL, Channel.IN_APP, Channel.SMS}
                : urgent ? new Channel[]{Channel.EMAIL, Channel.IN_APP} : new Channel[]{Channel.IN_APP};
        notifications.notify(authorization.identitiesWithPermission(Permissions.RISK_MANAGE), "risk.alert",
                Map.of("severity", e.severity(), "title", e.title()), "/security/alerts", "alert:" + e.alertId(),
                channels);
    }

    @ApplicationModuleListener
    void on(ElevationActivated e) {
        String name = identities.find(e.identityId()).map(i -> i.displayName()).orElse(e.identityId().toString());
        List<UUID> to = new java.util.ArrayList<>(authorization.identitiesWithPermission(Permissions.APPROVE_PRIVILEGED));
        to.add(e.identityId());
        notifications.notify(to.stream().distinct().toList(), "privileged.activated", Map.of("subjectName", name,
                "expiresAt", e.expiresAt(), "emergency", e.emergency()), "/privileged",
                "elevation:" + e.requestId(), Channel.EMAIL);
    }

    @ApplicationModuleListener
    void on(EngagementEndingSoon e) {
        if (e.sponsorOrManagerId() == null) {
            return;
        }
        String name = identities.find(e.identityId()).map(i -> i.displayName()).orElse("");
        notifications.notify(List.of(e.sponsorOrManagerId()), "engagement.ending", Map.of("subjectName", name,
                "endDate", e.endDate()), "/workforce", "ending:" + e.identityId() + ":" + e.endDate(), Channel.EMAIL);
    }

    @ApplicationModuleListener
    void on(ClientSecretRotationDue e) {
        notifications.notify(List.of(e.ownerIdentityId()), "client.secret_rotation", Map.of("clientId", e.clientId(),
                "ageDays", e.ageDays()), "/applications/" + e.applicationId(),
                "rotation:" + e.clientId() + ":" + java.time.LocalDate.now().withDayOfMonth(1), Channel.EMAIL);
    }

    @ApplicationModuleListener
    void on(ProvisioningJobFailed e) {
        if (e.dead()) {
            notifications.notify(authorization.identitiesWithPermission(Permissions.PROVISIONING_MANAGE),
                    "provisioning.dead", Map.of("jobId", e.jobId(), "error", e.error()), "/provisioning",
                    "job:" + e.jobId(), Channel.IN_APP);
        }
    }

    @ApplicationModuleListener
    void on(FindingOpened e) {
        if ("HIGH".equals(e.severity()) || "CRITICAL".equals(e.severity())) {
            notifications.notify(authorization.identitiesWithPermission(Permissions.REVIEW_MANAGE),
                    "governance.finding", Map.of("severity", e.severity(), "summary", e.summary()), "/governance",
                    "finding:" + e.findingId(), Channel.IN_APP);
        }
    }
}
