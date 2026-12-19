CREATE TABLE workflow.approval_process (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    subject_type         TEXT        NOT NULL,
    subject_id           UUID        NOT NULL,
    title                TEXT        NOT NULL,
    requester_id         UUID        NOT NULL,
    subject_identity_id  UUID,
    status               TEXT        NOT NULL,
    current_stage        INT         NOT NULL DEFAULT 0,
    expires_at           TIMESTAMPTZ NOT NULL,
    completed_at         TIMESTAMPTZ,
    outcome_comment      TEXT,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID
);
CREATE INDEX approval_process_subject_idx ON workflow.approval_process (tenant_id, subject_type, subject_id);
CREATE INDEX approval_process_status_idx ON workflow.approval_process (tenant_id, status, expires_at);

CREATE TABLE workflow.approval_stage (
    id                      UUID PRIMARY KEY,
    tenant_id               UUID        NOT NULL,
    process_id              UUID        NOT NULL REFERENCES workflow.approval_process (id) ON DELETE CASCADE,
    stage_order             INT         NOT NULL,
    name                    TEXT        NOT NULL,
    approver_ids            JSONB       NOT NULL,
    min_approvals           INT         NOT NULL,
    sla_hours               INT         NOT NULL,
    escalation_approver_id  UUID,
    status                  TEXT        NOT NULL,
    approvals               INT         NOT NULL DEFAULT 0,
    version                 BIGINT      NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL,
    created_by              UUID,
    updated_at              TIMESTAMPTZ NOT NULL,
    updated_by              UUID,
    UNIQUE (process_id, stage_order)
);

CREATE TABLE workflow.approval_task (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID        NOT NULL,
    process_id            UUID        NOT NULL REFERENCES workflow.approval_process (id) ON DELETE CASCADE,
    stage_id              UUID        NOT NULL REFERENCES workflow.approval_stage (id) ON DELETE CASCADE,
    assignee_id           UUID        NOT NULL,
    original_assignee_id  UUID,
    status                TEXT        NOT NULL,
    due_at                TIMESTAMPTZ NOT NULL,
    reminded_at           TIMESTAMPTZ,
    decided_at            TIMESTAMPTZ,
    decision_comment      TEXT,
    version               BIGINT      NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    created_by            UUID,
    updated_at            TIMESTAMPTZ NOT NULL,
    updated_by            UUID
);
CREATE INDEX approval_task_assignee_idx ON workflow.approval_task (tenant_id, assignee_id, status);
CREATE INDEX approval_task_due_idx ON workflow.approval_task (tenant_id, status, due_at);

CREATE TABLE workflow.delegation (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    delegator_id  UUID        NOT NULL,
    delegate_id   UUID        NOT NULL,
    valid_from    TIMESTAMPTZ NOT NULL,
    valid_until   TIMESTAMPTZ NOT NULL,
    reason        TEXT,
    revoked       BOOLEAN     NOT NULL DEFAULT false,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID,
    CHECK (delegator_id <> delegate_id),
    CHECK (valid_until > valid_from)
);
CREATE INDEX delegation_delegator_idx ON workflow.delegation (tenant_id, delegator_id);
