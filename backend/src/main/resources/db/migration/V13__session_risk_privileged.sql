CREATE TABLE session.device (
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    identity_id      UUID        NOT NULL,
    device_key_hash  TEXT        NOT NULL,
    name             TEXT        NOT NULL,
    platform         TEXT        NOT NULL,
    user_agent       TEXT,
    first_seen_at    TIMESTAMPTZ NOT NULL,
    last_seen_at     TIMESTAMPTZ NOT NULL,
    last_ip          TEXT,
    trusted          BOOLEAN     NOT NULL DEFAULT false,
    trusted_at       TIMESTAMPTZ,
    revoked_at       TIMESTAMPTZ,
    version          BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID,
    updated_at       TIMESTAMPTZ NOT NULL,
    updated_by       UUID,
    UNIQUE (tenant_id, identity_id, device_key_hash)
);

CREATE TABLE session.auth_event (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    identity_id   UUID,
    subject       TEXT,
    event_type    TEXT        NOT NULL,
    success       BOOLEAN     NOT NULL,
    ip_address    TEXT,
    client_id     TEXT,
    session_id    TEXT,
    error         TEXT,
    details       JSONB       NOT NULL DEFAULT '{}'::jsonb,
    occurred_at   TIMESTAMPTZ NOT NULL,
    event_hash    TEXT        NOT NULL,
    UNIQUE (tenant_id, event_hash)
);
CREATE INDEX auth_event_identity_idx ON session.auth_event (tenant_id, identity_id, occurred_at DESC);
CREATE INDEX auth_event_time_idx ON session.auth_event (tenant_id, occurred_at DESC);

CREATE TABLE session.event_cursor (
    tenant_id     UUID PRIMARY KEY,
    last_time_ms  BIGINT NOT NULL
);

CREATE TABLE risk.signal (
    id           UUID PRIMARY KEY,
    tenant_id    UUID        NOT NULL,
    identity_id  UUID        NOT NULL,
    signal_type  TEXT        NOT NULL,
    weight       INT         NOT NULL,
    details      JSONB       NOT NULL DEFAULT '{}'::jsonb,
    source       TEXT        NOT NULL,
    observed_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX risk_signal_identity_idx ON risk.signal (tenant_id, identity_id, observed_at DESC);

CREATE TABLE risk.score (
    identity_id      UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    score            INT         NOT NULL,
    level            TEXT        NOT NULL,
    factors          JSONB       NOT NULL,
    computed_at      TIMESTAMPTZ NOT NULL,
    override_level   TEXT,
    override_reason  TEXT,
    override_by      UUID,
    override_until   TIMESTAMPTZ
);
CREATE INDEX risk_score_level_idx ON risk.score (tenant_id, level);

CREATE TABLE risk.alert (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    identity_id   UUID,
    severity      TEXT        NOT NULL,
    title         TEXT        NOT NULL,
    status        TEXT        NOT NULL,
    assignee_id   UUID,
    notes         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    resolved_at   TIMESTAMPTZ,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID
);
CREATE INDEX risk_alert_status_idx ON risk.alert (tenant_id, status, created_at DESC);

CREATE TABLE privileged.access_request (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    requester_id         UUID        NOT NULL,
    role_id              UUID        NOT NULL,
    justification        TEXT        NOT NULL,
    ticket_ref           TEXT,
    duration_minutes     INT         NOT NULL,
    emergency            BOOLEAN     NOT NULL,
    status               TEXT        NOT NULL,
    approval_process_id  UUID,
    assignment_id        UUID,
    activated_at         TIMESTAMPTZ,
    expires_at           TIMESTAMPTZ,
    post_review_status   TEXT,
    post_reviewed_by     UUID,
    post_review_comment  TEXT,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID
);
CREATE INDEX privileged_request_requester_idx ON privileged.access_request (tenant_id, requester_id, created_at DESC);
CREATE INDEX privileged_request_status_idx ON privileged.access_request (tenant_id, status);

CREATE TABLE privileged.ssh_key (
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL,
    identity_id     UUID        NOT NULL,
    fingerprint     TEXT        NOT NULL,
    key_type        TEXT        NOT NULL,
    key_bits        INT         NOT NULL,
    public_key      TEXT        NOT NULL,
    comment         TEXT,
    expires_at      TIMESTAMPTZ NOT NULL,
    status          TEXT        NOT NULL,
    revoked_reason  TEXT,
    last_used_at    TIMESTAMPTZ,
    version         BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    created_by      UUID,
    updated_at      TIMESTAMPTZ NOT NULL,
    updated_by      UUID,
    UNIQUE (tenant_id, fingerprint)
);
CREATE INDEX ssh_key_identity_idx ON privileged.ssh_key (tenant_id, identity_id, status);
