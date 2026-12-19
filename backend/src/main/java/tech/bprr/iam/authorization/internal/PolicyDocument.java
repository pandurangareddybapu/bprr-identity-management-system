package tech.bprr.iam.authorization.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/**
 * Versioned tenant policy parameters supplied to OPA as {@code input.policy}. Rego logic lives in the policy
 * bundle (deploy/opa); tenants tune data, not code. Drafts can be tested before activation.
 */
@Entity
@Table(schema = "authz", name = "policy_document")
public class PolicyDocument extends TenantScopedEntity {

    public enum Status { DRAFT, ACTIVE, RETIRED }

    @Column(nullable = false, updatable = false)
    private String name;
    @Column(name = "doc_version", nullable = false, updatable = false)
    private int docVersion;
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.DRAFT;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> content;
    @Column(name = "change_note")
    private String changeNote;
    @Column(name = "activated_at")
    private Instant activatedAt;
    @Column(name = "activated_by")
    private UUID activatedBy;

    protected PolicyDocument() {
    }

    PolicyDocument(String name, int docVersion, Map<String, Object> content, String changeNote) {
        this.name = name;
        this.docVersion = docVersion;
        this.content = content;
        this.changeNote = changeNote;
    }

    void updateDraft(Map<String, Object> content, String changeNote) {
        if (status != Status.DRAFT) {
            throw ApiException.rule("policy_immutable", "Only drafts can be edited; create a new version");
        }
        this.content = content;
        this.changeNote = changeNote;
    }

    void activate(UUID by) {
        if (status != Status.DRAFT) {
            throw ApiException.rule("policy_not_draft", "Only drafts can be activated");
        }
        status = Status.ACTIVE;
        activatedAt = Instant.now();
        activatedBy = by;
    }

    void retire() {
        status = Status.RETIRED;
    }

    public String getName() { return name; }
    public int getDocVersion() { return docVersion; }
    public Status getStatus() { return status; }
    public Map<String, Object> getContent() { return content; }
    public String getChangeNote() { return changeNote; }
    public Instant getActivatedAt() { return activatedAt; }
    public UUID getActivatedBy() { return activatedBy; }
}
