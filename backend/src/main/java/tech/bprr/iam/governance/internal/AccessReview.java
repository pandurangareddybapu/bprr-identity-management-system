package tech.bprr.iam.governance.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.TenantScopedEntity;

/** Access certification campaign (spec: AccessReview). */
@Entity
@Table(schema = "governance", name = "access_review")
public class AccessReview extends TenantScopedEntity {

    public enum Scope { ALL, APPLICATION, ROLE, PRIVILEGED }
    public enum ReviewerStrategy { MANAGER, ROLE_OWNER, APPLICATION_OWNER, SPECIFIC }
    public enum Status { DRAFT, ACTIVE, COMPLETED, CANCELLED }

    @Column(nullable = false)
    private String name;
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false)
    private Scope scope;
    @Column(name = "scope_ref")
    private UUID scopeRef;
    @Enumerated(EnumType.STRING)
    @Column(name = "reviewer_strategy", nullable = false)
    private ReviewerStrategy reviewerStrategy;
    @Column(name = "specific_reviewer_id")
    private UUID specificReviewerId;
    @Column(name = "fallback_reviewer_id", nullable = false)
    private UUID fallbackReviewerId;
    @Column(name = "due_at", nullable = false)
    private Instant dueAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.DRAFT;
    @Column(name = "auto_revoke")
    private boolean autoRevoke = true;
    @Column(name = "recurrence_months")
    private Integer recurrenceMonths;
    @Column(name = "launched_at")
    private Instant launchedAt;
    @Column(name = "completed_at")
    private Instant completedAt;

    protected AccessReview() {
    }

    AccessReview(String name, String description, Scope scope, UUID scopeRef, ReviewerStrategy strategy,
                 UUID specificReviewerId, UUID fallbackReviewerId, Instant dueAt, boolean autoRevoke,
                 Integer recurrenceMonths) {
        this.name = name;
        this.description = description;
        this.scope = scope;
        this.scopeRef = scopeRef;
        this.reviewerStrategy = strategy;
        this.specificReviewerId = specificReviewerId;
        this.fallbackReviewerId = fallbackReviewerId;
        this.dueAt = dueAt;
        this.autoRevoke = autoRevoke;
        this.recurrenceMonths = recurrenceMonths;
    }

    void launch() {
        if (status != Status.DRAFT) {
            throw ApiException.rule("invalid_state", "Only draft campaigns can be launched");
        }
        status = Status.ACTIVE;
        launchedAt = Instant.now();
    }

    void complete() {
        status = Status.COMPLETED;
        completedAt = Instant.now();
    }

    void cancel() {
        if (status == Status.COMPLETED) {
            throw ApiException.rule("invalid_state", "Completed campaigns cannot be cancelled");
        }
        status = Status.CANCELLED;
        completedAt = Instant.now();
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public Scope getScope() { return scope; }
    public UUID getScopeRef() { return scopeRef; }
    public ReviewerStrategy getReviewerStrategy() { return reviewerStrategy; }
    public UUID getSpecificReviewerId() { return specificReviewerId; }
    public UUID getFallbackReviewerId() { return fallbackReviewerId; }
    public Instant getDueAt() { return dueAt; }
    public Status getStatus() { return status; }
    public boolean isAutoRevoke() { return autoRevoke; }
    public Integer getRecurrenceMonths() { return recurrenceMonths; }
    public Instant getLaunchedAt() { return launchedAt; }
    public Instant getCompletedAt() { return completedAt; }
}
