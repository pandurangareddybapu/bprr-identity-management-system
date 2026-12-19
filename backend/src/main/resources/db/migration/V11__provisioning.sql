CREATE TABLE provisioning.connector (
    id                     UUID PRIMARY KEY,
    tenant_id              UUID        NOT NULL,
    application_id         UUID        NOT NULL,
    name                   TEXT        NOT NULL,
    connector_type         TEXT        NOT NULL,
    base_url               TEXT        NOT NULL,
    auth_type              TEXT        NOT NULL,
    encrypted_credentials  TEXT,
    settings               JSONB       NOT NULL DEFAULT '{}'::jsonb,
    attribute_mappings     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    deprovision_action     TEXT        NOT NULL DEFAULT 'DISABLE',
    enabled                BOOLEAN     NOT NULL DEFAULT false,
    last_reconciled_at     TIMESTAMPTZ,
    version                BIGINT      NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    created_by             UUID,
    updated_at             TIMESTAMPTZ NOT NULL,
    updated_by             UUID,
    UNIQUE (tenant_id, name)
);
CREATE INDEX connector_application_idx ON provisioning.connector (tenant_id, application_id);

CREATE TABLE provisioning.provisioned_account (
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL,
    connector_id    UUID        NOT NULL REFERENCES provisioning.connector (id) ON DELETE CASCADE,
    identity_id     UUID        NOT NULL,
    external_id     TEXT        NOT NULL,
    status          TEXT        NOT NULL,
    groups          JSONB       NOT NULL DEFAULT '[]'::jsonb,
    attributes_hash TEXT,
    last_synced_at  TIMESTAMPTZ,
    version         BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    created_by      UUID,
    updated_at      TIMESTAMPTZ NOT NULL,
    updated_by      UUID,
    UNIQUE (connector_id, identity_id),
    UNIQUE (connector_id, external_id)
);

CREATE TABLE provisioning.provisioning_job (
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    connector_id     UUID        NOT NULL REFERENCES provisioning.connector (id) ON DELETE CASCADE,
    identity_id      UUID,
    operation        TEXT        NOT NULL,
    idempotency_key  TEXT        NOT NULL,
    status           TEXT        NOT NULL,
    attempts         INT         NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ NOT NULL,
    locked_at        TIMESTAMPTZ,
    last_error       TEXT,
    result           JSONB       NOT NULL DEFAULT '{}'::jsonb,
    correlation_id   TEXT        NOT NULL,
    trigger_reason   TEXT,
    completed_at     TIMESTAMPTZ,
    version          BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID,
    updated_at       TIMESTAMPTZ NOT NULL,
    updated_by       UUID
);
-- At most one pending job per idempotency key: repeated triggers coalesce.
CREATE UNIQUE INDEX provisioning_job_pending_key ON provisioning.provisioning_job (tenant_id, idempotency_key)
    WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX provisioning_job_due_idx ON provisioning.provisioning_job (status, next_attempt_at);
CREATE INDEX provisioning_job_identity_idx ON provisioning.provisioning_job (tenant_id, identity_id, created_at DESC);
