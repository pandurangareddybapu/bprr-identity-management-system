package tech.bprr.iam.privacy.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.web.RequestMetadata;
import tech.bprr.iam.workflow.ApprovalWorkflow;
import tech.bprr.iam.workflow.ApprovalWorkflow.StageSpec;
import tech.bprr.iam.workflow.ApprovalWorkflow.StartApproval;
import tech.bprr.iam.workflow.WorkflowEvents.ApprovalProcessCompleted;

@Service
@Transactional
public class PrivacyService {

    static final String SUBJECT_TYPE = "DATA_SUBJECT_REQUEST";

    public record ConsentState(String purposeKey, int purposeVersion, String title, boolean required,
                               String status, Instant recordedAt, boolean upToDate) {
    }

    private final PurposeRepository purposes;
    private final DsrRepository requests;
    private final JdbcTemplate jdbc;
    private final IdentityDirectory identities;
    private final AuthorizationService authorization;
    private final ApprovalWorkflow workflow;
    private final AuditLog audit;

    PrivacyService(PurposeRepository purposes, DsrRepository requests, JdbcTemplate jdbc,
                   IdentityDirectory identities, AuthorizationService authorization, ApprovalWorkflow workflow,
                   AuditLog audit) {
        this.purposes = purposes;
        this.requests = requests;
        this.jdbc = jdbc;
        this.identities = identities;
        this.authorization = authorization;
        this.workflow = workflow;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ purposes and consent

    @Transactional(readOnly = true)
    public List<ConsentPurpose> activePurposes() {
        return purposes.findByActiveTrueOrderByKey();
    }

    /** Publishing a new version deactivates the previous one; existing consents then require renewal. */
    public ConsentPurpose publishPurpose(String key, String title, String description, String legalBasis,
                                         boolean required) {
        if (!key.matches("^[a-z][a-z0-9_.-]{2,63}$")) {
            throw ApiException.badRequest("invalid_key", "Purpose key must be lowercase, 3-64 chars");
        }
        int next = purposes.findTopByKeyOrderByPurposeVersionDesc(key).map(p -> p.getPurposeVersion() + 1).orElse(1);
        purposes.findByKeyAndActiveTrue(key).ifPresent(ConsentPurpose::deactivate);
        purposes.flush();
        ConsentPurpose p = purposes.save(new ConsentPurpose(key, next, title, description, legalBasis, required));
        audit.record(AuditEntry.of("privacy.purpose_published", "consent_purpose", p.getId()).detail("key", key)
                .detail("version", next).build());
        return p;
    }

    public void recordConsent(UUID identityId, String purposeKey, boolean granted, String source) {
        ConsentPurpose p = purposes.findByKeyAndActiveTrue(purposeKey)
                .orElseThrow(() -> ApiException.notFound("Consent purpose", purposeKey));
        if (!granted && p.isRequired()) {
            throw ApiException.rule("consent_required", "This purpose is required to use the service; request"
                    + " account erasure instead");
        }
        jdbc.update("""
                INSERT INTO privacy.consent (id, tenant_id, identity_id, purpose_key, purpose_version, status, source,
                    recorded_at, ip_address) VALUES (?,?,?,?,?,?,?,now(),?)""", Ids.newId(), TenantContext.require(),
                identityId, purposeKey, p.getPurposeVersion(), granted ? "GRANTED" : "WITHDRAWN", source,
                RequestMetadata.current().map(RequestMetadata.Data::clientIp).orElse(null));
        audit.record(AuditEntry.of(granted ? "privacy.consent_granted" : "privacy.consent_withdrawn", "consent",
                purposeKey).subject(identityId).detail("version", p.getPurposeVersion()).build());
    }

    @Transactional(readOnly = true)
    public List<ConsentState> consentsOf(UUID identityId) {
        return activePurposes().stream().map(p -> {
            Map<String, Object> last = jdbc.queryForList("""
                    SELECT status, purpose_version, recorded_at FROM privacy.consent
                    WHERE tenant_id = ? AND identity_id = ? AND purpose_key = ? ORDER BY recorded_at DESC LIMIT 1""",
                    TenantContext.require(), identityId, p.getKey()).stream().findFirst().orElse(null);
            String status = last == null ? "NONE" : (String) last.get("status");
            int version = last == null ? 0 : ((Number) last.get("purpose_version")).intValue();
            Instant at = last == null ? null : ((Timestamp) last.get("recorded_at")).toInstant();
            return new ConsentState(p.getKey(), p.getPurposeVersion(), p.getTitle(), p.isRequired(), status, at,
                    "GRANTED".equals(status) && version == p.getPurposeVersion());
        }).toList();
    }

    // ------------------------------------------------------------------ data subject requests

    public DataSubjectRequest submit(UUID identityId, DataSubjectRequest.Type type, String details) {
        UUID me = Actors.requireIdentity();
        if (!me.equals(identityId) && !Actors.require().has(Permissions.PRIVACY_MANAGE)) {
            throw ApiException.forbidden("Requests can be submitted for yourself or by a privacy officer");
        }
        identities.require(identityId);
        DataSubjectRequest r = requests.save(new DataSubjectRequest(identityId, type, details,
                Instant.now().plus(Duration.ofDays(30))));
        audit.record(AuditEntry.of("privacy.dsr_submitted", "data_subject_request", r.getId()).subject(identityId)
                .detail("type", type).build());
        switch (type) {
            case ACCESS, EXPORT -> r.complete(Actors.SYSTEM, export(identityId));
            case ERASURE -> r.awaitApproval(workflow.start(new StartApproval(SUBJECT_TYPE, r.getId(),
                    "Erasure request for identity " + identityId, me, identityId,
                    List.of(new StageSpec("Privacy officer approval",
                            authorization.identitiesWithPermission(Permissions.PRIVACY_MANAGE), 1, 72, null)),
                    Duration.ofDays(25))));
            case RECTIFICATION, RESTRICTION -> r.inProgress();
        }
        return r;
    }

    @ApplicationModuleListener
    void on(ApprovalProcessCompleted e) {
        if (!SUBJECT_TYPE.equals(e.subjectType())) {
            return;
        }
        DataSubjectRequest r = requests.findById(e.subjectId()).orElse(null);
        if (r == null || r.getStatus() != DataSubjectRequest.Status.PENDING_APPROVAL) {
            return;
        }
        switch (e.outcome()) {
            case APPROVED -> {
                authorization.revokeAll(r.getIdentityId(), "data subject erasure");
                identities.anonymize(r.getIdentityId(), "data subject request " + r.getId());
                jdbc.update("UPDATE privacy.consent SET ip_address = NULL WHERE tenant_id = ? AND identity_id = ?",
                        TenantContext.require(), r.getIdentityId());
                r.complete(Actors.SYSTEM, null);
                audit.record(AuditEntry.of("privacy.erasure_completed", "data_subject_request", r.getId())
                        .subject(r.getIdentityId()).build());
            }
            default -> r.reject(Actors.SYSTEM, "erasure " + e.outcome().name().toLowerCase()
                    + (e.comment() == null ? "" : ": " + e.comment()));
        }
    }

    /** Privacy officer closes rectification/restriction requests after handling them. */
    public DataSubjectRequest resolve(UUID id, boolean completed, String note) {
        DataSubjectRequest r = requests.findById(id).orElseThrow(() -> ApiException.notFound("Request", id));
        if (r.getType() == DataSubjectRequest.Type.ERASURE) {
            throw ApiException.rule("use_approval", "Erasure requests are decided through the approval inbox");
        }
        if (completed) {
            r.complete(Actors.requireIdentity(), r.getExportData());
        } else {
            r.reject(Actors.requireIdentity(), note);
        }
        audit.record(AuditEntry.of("privacy.dsr_resolved", "data_subject_request", id).subject(r.getIdentityId())
                .detail("completed", completed).reason(note).build());
        return r;
    }

    private Map<String, Object> export(UUID identityId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", Instant.now().toString());
        out.put("identity", identities.exportPersonalData(identityId));
        out.put("consents", jdbc.queryForList("""
                SELECT purpose_key, purpose_version, status, source, recorded_at::text FROM privacy.consent
                WHERE tenant_id = ? AND identity_id = ? ORDER BY recorded_at""", TenantContext.require(), identityId));
        out.put("access", authorization.activeAssignments(identityId).stream().map(a -> Map.of("role",
                String.valueOf(a.roleName()), "source", a.source().name(), "since", String.valueOf(a.validFrom()),
                "until", String.valueOf(a.validUntil()))).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public List<DataSubjectRequest> requestsOf(UUID identityId) {
        return requests.findByIdentityIdOrderByCreatedAtDesc(identityId);
    }

    @Transactional(readOnly = true)
    public Page<DataSubjectRequest> all(DataSubjectRequest.Status status, Pageable p) {
        return status == null ? requests.findAll(p) : requests.findByStatus(status, p);
    }

    @Transactional(readOnly = true)
    public DataSubjectRequest get(UUID id) {
        DataSubjectRequest r = requests.findById(id).orElseThrow(() -> ApiException.notFound("Request", id));
        if (!r.getIdentityId().equals(Actors.requireIdentity()) && !Actors.require().has(Permissions.PRIVACY_MANAGE)) {
            throw ApiException.forbidden("Not permitted");
        }
        return r;
    }
}
