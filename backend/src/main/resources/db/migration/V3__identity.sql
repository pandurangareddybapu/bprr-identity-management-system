CREATE TABLE identity.identity (
    id                     UUID PRIMARY KEY,
    tenant_id              UUID        NOT NULL,
    identity_type          TEXT        NOT NULL,
    lifecycle_status       TEXT        NOT NULL,
    username               TEXT        NOT NULL,
    external_subject       TEXT,
    privileged             BOOLEAN     NOT NULL DEFAULT false,
    verification_state     TEXT        NOT NULL DEFAULT 'UNVERIFIED',
    mfa_enrolled           BOOLEAN     NOT NULL DEFAULT false,
    last_authenticated_at  TIMESTAMPTZ,
    merged_into_id         UUID REFERENCES identity.identity (id),
    given_name             TEXT,
    family_name            TEXT,
    display_name           TEXT        NOT NULL,
    email                  TEXT,
    phone                  TEXT,
    locale                 TEXT        NOT NULL DEFAULT 'en',
    timezone               TEXT        NOT NULL DEFAULT 'UTC',
    attributes             JSONB       NOT NULL DEFAULT '{}'::jsonb,
    normalized_name        TEXT,
    version                BIGINT      NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    created_by             UUID,
    updated_at             TIMESTAMPTZ NOT NULL,
    updated_by             UUID,
    UNIQUE (tenant_id, username),
    UNIQUE (tenant_id, external_subject)
);
CREATE INDEX identity_tenant_status_idx ON identity.identity (tenant_id, lifecycle_status, identity_type);
CREATE INDEX identity_tenant_name_idx ON identity.identity (tenant_id, normalized_name);
CREATE INDEX identity_tenant_email_idx ON identity.identity (tenant_id, lower(email));

CREATE TABLE identity.identity_identifier (
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    identity_id      UUID        NOT NULL REFERENCES identity.identity (id) ON DELETE CASCADE,
    identifier_type  TEXT        NOT NULL,
    value            TEXT        NOT NULL,
    normalized_value TEXT        NOT NULL,
    is_primary       BOOLEAN     NOT NULL DEFAULT false,
    verified_at      TIMESTAMPTZ,
    version          BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID,
    updated_at       TIMESTAMPTZ NOT NULL,
    updated_by       UUID,
    UNIQUE (tenant_id, identifier_type, normalized_value)
);
CREATE INDEX identity_identifier_identity_idx ON identity.identity_identifier (identity_id);

CREATE TABLE identity.identity_relationship (
    id                UUID PRIMARY KEY,
    tenant_id         UUID        NOT NULL,
    from_identity_id  UUID        NOT NULL REFERENCES identity.identity (id) ON DELETE CASCADE,
    to_identity_id    UUID        NOT NULL REFERENCES identity.identity (id) ON DELETE CASCADE,
    relationship_type TEXT        NOT NULL,
    valid_from        TIMESTAMPTZ NOT NULL,
    valid_until       TIMESTAMPTZ,
    version           BIGINT      NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    created_by        UUID,
    updated_at        TIMESTAMPTZ NOT NULL,
    updated_by        UUID,
    CHECK (from_identity_id <> to_identity_id),
    CHECK (valid_until IS NULL OR valid_until > valid_from)
);
CREATE INDEX identity_relationship_from_idx ON identity.identity_relationship (tenant_id, from_identity_id, relationship_type);
CREATE INDEX identity_relationship_to_idx ON identity.identity_relationship (tenant_id, to_identity_id, relationship_type);

CREATE TABLE identity.identity_status_history (
    id           UUID PRIMARY KEY,
    tenant_id    UUID        NOT NULL,
    identity_id  UUID        NOT NULL REFERENCES identity.identity (id) ON DELETE CASCADE,
    from_status  TEXT,
    to_status    TEXT        NOT NULL,
    reason       TEXT,
    changed_by   UUID        NOT NULL,
    changed_at   TIMESTAMPTZ NOT NULL
);
CREATE INDEX identity_status_history_idx ON identity.identity_status_history (identity_id, changed_at DESC);

CREATE TABLE identity.bulk_job (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    job_type      TEXT        NOT NULL,
    status        TEXT        NOT NULL,
    total_rows    INT         NOT NULL DEFAULT 0,
    succeeded     INT         NOT NULL DEFAULT 0,
    failed        INT         NOT NULL DEFAULT 0,
    errors        JSONB       NOT NULL DEFAULT '[]'::jsonb,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID
);
