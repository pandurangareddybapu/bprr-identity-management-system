CREATE SCHEMA IF NOT EXISTS access_request;

CREATE TABLE access_request.access_request (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    requester_id         UUID        NOT NULL,
    subject_identity_id  UUID        NOT NULL,
    status               TEXT        NOT NULL,
    justification        TEXT        NOT NULL,
    requested_days       INT,
    approval_process_id  UUID,
    sod_findings         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    resubmitted_from     UUID REFERENCES access_request.access_request (id),
    decided_at           TIMESTAMPTZ,
    fulfilled_at         TIMESTAMPTZ,
    outcome_comment      TEXT,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID
);
CREATE INDEX access_request_requester_idx ON access_request.access_request (tenant_id, requester_id, created_at DESC);
CREATE INDEX access_request_subject_idx ON access_request.access_request (tenant_id, subject_identity_id, created_at DESC);
CREATE INDEX access_request_status_idx ON access_request.access_request (tenant_id, status);

CREATE TABLE access_request.access_request_item (
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL,
    request_id      UUID        NOT NULL REFERENCES access_request.access_request (id) ON DELETE CASCADE,
    role_id         UUID        NOT NULL,
    role_name       TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    assignment_id   UUID,
    failure_reason  TEXT,
    version         BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    created_by      UUID,
    updated_at      TIMESTAMPTZ NOT NULL,
    updated_by      UUID
);
CREATE INDEX access_request_item_request_idx ON access_request.access_request_item (request_id);
