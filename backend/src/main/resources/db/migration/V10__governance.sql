CREATE TABLE governance.access_review (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    name                 TEXT        NOT NULL,
    description          TEXT,
    scope_type           TEXT        NOT NULL,
    scope_ref            UUID,
    reviewer_strategy    TEXT        NOT NULL,
    specific_reviewer_id UUID,
    fallback_reviewer_id UUID        NOT NULL,
    due_at               TIMESTAMPTZ NOT NULL,
    status               TEXT        NOT NULL,
    auto_revoke          BOOLEAN     NOT NULL DEFAULT true,
    recurrence_months    INT,
    launched_at          TIMESTAMPTZ,
    completed_at         TIMESTAMPTZ,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID
);
CREATE INDEX access_review_status_idx ON governance.access_review (tenant_id, status, due_at);

CREATE TABLE governance.access_review_item (
    id             UUID PRIMARY KEY,
    tenant_id      UUID        NOT NULL,
    review_id      UUID        NOT NULL REFERENCES governance.access_review (id) ON DELETE CASCADE,
    assignment_id  UUID        NOT NULL,
    identity_id    UUID        NOT NULL,
    role_id        UUID        NOT NULL,
    role_name      TEXT        NOT NULL,
    privileged     BOOLEAN     NOT NULL,
    reviewer_id    UUID        NOT NULL,
    decision       TEXT        NOT NULL,
    comment        TEXT,
    decided_at     TIMESTAMPTZ,
    decided_by     UUID,
    version        BIGINT      NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID,
    updated_at     TIMESTAMPTZ NOT NULL,
    updated_by     UUID,
    UNIQUE (review_id, assignment_id)
);
CREATE INDEX access_review_item_reviewer_idx ON governance.access_review_item (tenant_id, reviewer_id, decision);

CREATE TABLE governance.finding (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    finding_type  TEXT        NOT NULL,
    identity_id   UUID,
    reference     TEXT        NOT NULL,
    severity      TEXT        NOT NULL,
    summary       TEXT        NOT NULL,
    details       JSONB       NOT NULL DEFAULT '{}'::jsonb,
    status        TEXT        NOT NULL,
    resolution    TEXT,
    resolved_by   UUID,
    resolved_at   TIMESTAMPTZ,
    last_seen_at  TIMESTAMPTZ NOT NULL,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID
);
CREATE UNIQUE INDEX finding_open_unique ON governance.finding (tenant_id, finding_type, reference) WHERE status = 'OPEN';
