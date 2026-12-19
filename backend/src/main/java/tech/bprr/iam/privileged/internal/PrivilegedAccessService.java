package tech.bprr.iam.privileged.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationEvents.RoleRevoked;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.AuthorizationService.RoleSummary;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.privileged.PrivilegedEvents.ElevationActivated;
import tech.bprr.iam.risk.RiskEvents.RiskSignalReported;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;
import tech.bprr.iam.workflow.ApprovalWorkflow;
import tech.bprr.iam.workflow.ApprovalWorkflow.StageSpec;
import tech.bprr.iam.workflow.ApprovalWorkflow.StartApproval;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalProcessCompleted;

@Service
@Transactional
public class PrivilegedAccessService {

    private static final Logger log = LoggerFactory.getLogger(PrivilegedAccessService.class);
    static final String SUBJECT_TYPE = "PRIVILEGED_ELEVATION";
    static final int EMERGENCY_MAX_MINUTES = 60;

    private final PrivilegedRequestRepository requests;
    private final SshKeyRepository keys;
    private final AuthorizationService authorization;
    private final ApprovalWorkflow workflow;
    private final IdentityDirectory identities;
    private final KeycloakAdminClient keycloak;
    private final TenantRegistry tenants;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    PrivilegedAccessService(PrivilegedRequestRepository requests, SshKeyRepository keys,
                            AuthorizationService authorization, ApprovalWorkflow workflow,
                            IdentityDirectory identities, KeycloakAdminClient keycloak, TenantRegistry tenants,
                            AuditLog audit, ApplicationEventPublisher events) {
        this.requests = requests;
        this.keys = keys;
        this.authorization = authorization;
        this.workflow = workflow;
        this.identities = identities;
        this.keycloak = keycloak;
        this.tenants = tenants;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ elevation

    public PrivilegedRequest request(UUID roleId, String justification, String ticketRef, int minutes,
                                     boolean emergency) {
        CurrentActor actor = Actors.require();
        UUID me = Actors.requireIdentity();
        RoleSummary role = authorization.findRole(roleId).orElseThrow(() -> ApiException.notFound("Role", roleId));
        if (!role.privileged() || !"ACTIVE".equals(role.status())) {
            throw ApiException.rule("not_privileged", "Elevation is only for active privileged roles");
        }
        int max = tenants.require(TenantContext.require()).policy().breakGlassMaxMinutes();
        if (minutes < 15 || minutes > (emergency ? Math.min(max, EMERGENCY_MAX_MINUTES) : max)) {
            throw ApiException.badRequest("invalid_duration", "Duration must be 15-"
                    + (emergency ? Math.min(max, EMERGENCY_MAX_MINUTES) : max) + " minutes");
        }
        if (authorization.activeAssignments(me).stream().anyMatch(a -> a.roleId().equals(roleId))) {
            throw ApiException.rule("already_assigned", "You already hold this role");
        }
        PrivilegedRequest r = requests.save(new PrivilegedRequest(me, roleId, justification, ticketRef, minutes,
                emergency));
        if (emergency) {
            if (!actor.strongAuthentication()) {
                throw ApiException.forbidden("Break-glass requires a multi-factor authenticated session");
            }
            activate(r);
            events.publishEvent(new RiskSignalReported(TenantContext.require(), me, "BREAK_GLASS", 20,
                    "emergency elevation to " + role.name()));
            audit.record(AuditEntry.of("privileged.break_glass_activated", "privileged_request", r.getId())
                    .subject(me).detail("role", role.name()).detail("minutes", minutes).reason(justification)
                    .build());
            return r;
        }
        List<StageSpec> stages = new ArrayList<>();
        if (role.ownerIdentityId() != null) {
            stages.add(new StageSpec("Role owner approval", List.of(role.ownerIdentityId()), 1, 4, null));
        }
        stages.add(new StageSpec("Security approval", authorization.identitiesWithPermission(
                Permissions.APPROVE_PRIVILEGED), 1, 4, null));
        UUID process = workflow.start(new StartApproval(SUBJECT_TYPE, r.getId(), "Privileged elevation: "
                + role.name() + " for " + minutes + " min", me, me, stages, Duration.ofHours(24)));
        r.awaitApproval(process);
        audit.record(AuditEntry.of("privileged.elevation_requested", "privileged_request", r.getId()).subject(me)
                .detail("role", role.name()).detail("minutes", minutes).detail("ticket", ticketRef)
                .reason(justification).build());
        return r;
    }

    private void activate(PrivilegedRequest r) {
        Instant until = Instant.now().plus(r.getDurationMinutes(), ChronoUnit.MINUTES);
        var a = authorization.assign(new AssignCommand(r.getRequesterId(), r.getRoleId(), null, until,
                r.isEmergency() ? AssignmentSource.BREAK_GLASS : AssignmentSource.JIT, r.getId().toString(), null,
                r.getJustification(), false));
        r.activate(a.id(), until);
        events.publishEvent(new ElevationActivated(TenantContext.require(), r.getId(), r.getRequesterId(),
                r.getRoleId(), r.isEmergency(), until));
    }

    @ApplicationModuleListener
    void on(ApprovalProcessCompleted e) {
        if (!SUBJECT_TYPE.equals(e.subjectType())) {
            return;
        }
        PrivilegedRequest r = requests.findById(e.subjectId()).orElse(null);
        if (r == null || r.getStatus() != PrivilegedRequest.Status.PENDING_APPROVAL) {
            return;
        }
        switch (e.outcome()) {
            case APPROVED -> {
                activate(r);
                audit.record(AuditEntry.of("privileged.elevation_activated", "privileged_request", r.getId())
                        .subject(r.getRequesterId()).detail("expiresAt", r.getExpiresAt()).build());
            }
            case REJECTED, EXPIRED -> r.close(PrivilegedRequest.Status.REJECTED);
            case CANCELLED -> r.close(PrivilegedRequest.Status.CANCELLED);
        }
    }

    /** When the elevation ends (expiry or revocation) all sessions are ended so elevated tokens stop refreshing. */
    @ApplicationModuleListener
    void on(RoleRevoked e) {
        requests.findByAssignmentId(e.assignmentId()).ifPresent(r -> {
            r.close(e.reason() != null && e.reason().contains("validity") ? PrivilegedRequest.Status.EXPIRED
                    : PrivilegedRequest.Status.REVOKED);
            identities.find(r.getRequesterId()).map(IdentitySummary::externalSubject).ifPresent(sub -> {
                try {
                    keycloak.logoutUser(tenants.require(TenantContext.require()).realm(), sub);
                } catch (RuntimeException ex) {
                    log.warn("Could not end sessions after elevation end for {}: {}", r.getRequesterId(),
                            ex.getMessage());
                }
            });
            audit.record(AuditEntry.of("privileged.elevation_ended", "privileged_request", r.getId())
                    .subject(r.getRequesterId()).detail("status", r.getStatus()).build());
        });
    }

    public PrivilegedRequest cancel(UUID id) {
        PrivilegedRequest r = load(id);
        if (!r.getRequesterId().equals(Actors.requireIdentity())) {
            throw ApiException.forbidden("Only the requester can cancel");
        }
        if (r.getStatus() != PrivilegedRequest.Status.PENDING_APPROVAL) {
            throw ApiException.rule("not_pending", "Only pending requests can be cancelled");
        }
        workflow.cancel(r.getApprovalProcessId(), "cancelled by requester");
        r.close(PrivilegedRequest.Status.CANCELLED);
        return r;
    }

    /** Ends an active elevation early (requester or security operator). */
    public PrivilegedRequest revoke(UUID id, String reason) {
        PrivilegedRequest r = load(id);
        boolean self = r.getRequesterId().equals(Actors.requireIdentity());
        if (!self && !Actors.require().has(Permissions.PRIVILEGED_MANAGE)) {
            throw ApiException.forbidden("Not permitted");
        }
        if (r.getStatus() != PrivilegedRequest.Status.ACTIVE) {
            throw ApiException.rule("not_active", "Elevation is not active");
        }
        authorization.revoke(r.getAssignmentId(), reason, AssignmentSource.BREAK_GLASS);
        return r;
    }

    public PrivilegedRequest postReview(UUID id, boolean accepted, String comment) {
        PrivilegedRequest r = load(id);
        UUID me = Actors.requireIdentity();
        if (me.equals(r.getRequesterId())) {
            throw ApiException.rule("self_review", "Break-glass use must be reviewed by someone else");
        }
        r.postReview(accepted ? PrivilegedRequest.PostReview.ACCEPTED : PrivilegedRequest.PostReview.FLAGGED, me,
                comment);
        audit.record(AuditEntry.of("privileged.break_glass_reviewed", "privileged_request", id)
                .subject(r.getRequesterId()).detail("accepted", accepted).reason(comment).build());
        if (!accepted) {
            events.publishEvent(new RiskSignalReported(TenantContext.require(), r.getRequesterId(),
                    "BREAK_GLASS_FLAGGED", 40, "post-review flagged emergency access"));
        }
        return r;
    }

    @Transactional(readOnly = true)
    public Page<PrivilegedRequest> mine(Pageable p) {
        return requests.findByRequesterId(Actors.requireIdentity(), p);
    }

    @Transactional(readOnly = true)
    public Page<PrivilegedRequest> all(Pageable p) {
        return requests.findAll(p);
    }

    @Transactional(readOnly = true)
    public List<PrivilegedRequest> pendingPostReviews() {
        return requests.findByPostReviewStatus(PrivilegedRequest.PostReview.PENDING);
    }

    /** Identities that currently hold privileged access, with the privileged roles held. */
    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> privilegedIdentities() {
        var byIdentity = authorization.activeAssignmentsPrivileged().stream()
                .collect(Collectors.groupingBy(AuthorizationService.AssignmentSummary::identityId));
        List<java.util.Map<String, Object>> out = new ArrayList<>();
        identities.findAll(byIdentity.keySet()).forEach(i -> out.add(java.util.Map.of("identityId", i.id(),
                "displayName", i.displayName(), "status", i.status().name(), "mfaEnrolled", i.mfaEnrolled(),
                "roles", byIdentity.get(i.id()).stream().map(a -> java.util.Map.of("role", a.roleName(),
                        "source", a.source().name(), "validUntil", String.valueOf(a.validUntil()))).toList())));
        return out;
    }

    // ------------------------------------------------------------------ SSH keys

    public SshKey registerKey(UUID identityId, String publicKey, String comment, Instant expiresAt) {
        SshKeys.Parsed parsed = SshKeys.parse(publicKey);
        Instant max = Instant.now().plus(366, ChronoUnit.DAYS);
        Instant exp = expiresAt == null ? Instant.now().plus(180, ChronoUnit.DAYS) : expiresAt;
        if (exp.isBefore(Instant.now()) || exp.isAfter(max)) {
            throw ApiException.badRequest("invalid_expiry", "SSH keys must expire within one year");
        }
        if (keys.existsByFingerprint(parsed.fingerprint())) {
            throw ApiException.conflict("key_registered", "This key is already registered");
        }
        SshKey k = keys.save(new SshKey(identityId, parsed, comment, exp));
        audit.record(AuditEntry.of("privileged.ssh_key_registered", "ssh_key", k.getId()).subject(identityId)
                .detail("fingerprint", parsed.fingerprint()).detail("type", parsed.type()).build());
        return k;
    }

    public SshKey revokeKey(UUID identityId, UUID keyId, String reason) {
        SshKey k = keys.findById(keyId).filter(x -> x.getIdentityId().equals(identityId))
                .orElseThrow(() -> ApiException.notFound("SSH key", keyId));
        k.revoke(reason);
        audit.record(AuditEntry.of("privileged.ssh_key_revoked", "ssh_key", keyId).subject(identityId).reason(reason)
                .build());
        return k;
    }

    @Transactional(readOnly = true)
    public List<SshKey> keysOf(UUID identityId) {
        return keys.findByIdentityIdOrderByCreatedAtDesc(identityId);
    }

    /** authorized_keys content for a bastion/PAM: only usable keys of an ACTIVE identity. */
    @Transactional(readOnly = true)
    public String authorizedKeys(String username) {
        IdentitySummary i = identities.findByIdentifier("USERNAME", username)
                .filter(x -> x.status().accountEnabled()).orElse(null);
        if (i == null) {
            return "";
        }
        return keys.findByIdentityIdOrderByCreatedAtDesc(i.id()).stream().filter(SshKey::usable)
                .map(k -> k.getPublicKey() + " " + i.username()).collect(Collectors.joining("\n"));
    }

    public int expireKeys() {
        List<SshKey> expired = keys.findExpired(Instant.now());
        expired.forEach(SshKey::expire);
        return expired.size();
    }

    private PrivilegedRequest load(UUID id) {
        return requests.findById(id).orElseThrow(() -> ApiException.notFound("Privileged request", id));
    }
}
