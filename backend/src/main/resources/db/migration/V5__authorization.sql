CREATE TABLE authz.permission (
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL,
    perm_key        TEXT        NOT NULL,
    resource        TEXT        NOT NULL,
    action          TEXT        NOT NULL,
    scope_type      TEXT        NOT NULL DEFAULT 'TENANT',
    description     TEXT,
    system          BOOLEAN     NOT NULL DEFAULT false,
    application_id  UUID,
    version         BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    created_by      UUID,
    updated_at      TIMESTAMPTZ NOT NULL,
    updated_by      UUID,
    UNIQUE (tenant_id, perm_key)
);

CREATE TABLE authz.role (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    name                 TEXT        NOT NULL,
    description          TEXT,
    role_type            TEXT        NOT NULL,
    application_id       UUID,
    owner_identity_id    UUID,
    requestable          BOOLEAN     NOT NULL DEFAULT false,
    privileged           BOOLEAN     NOT NULL DEFAULT false,
    max_assignment_days  INT,
    status               TEXT        NOT NULL DEFAULT 'ACTIVE',
    system               BOOLEAN     NOT NULL DEFAULT false,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID,
    UNIQUE (tenant_id, name)
);

CREATE TABLE authz.role_inheritance (
    role_id           UUID NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    inherits_role_id  UUID NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, inherits_role_id),
    CHECK (role_id <> inherits_role_id)
);

CREATE TABLE authz.role_permission (
    role_id        UUID NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    permission_id  UUID NOT NULL REFERENCES authz.permission (id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE authz.role_entitlement (
    role_id         UUID NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    entitlement_id  UUID NOT NULL,
    PRIMARY KEY (role_id, entitlement_id)
);

CREATE TABLE authz.role_assignment (
    id                 UUID PRIMARY KEY,
    tenant_id          UUID        NOT NULL,
    identity_id        UUID        NOT NULL,
    role_id            UUID        NOT NULL REFERENCES authz.role (id),
    valid_from         TIMESTAMPTZ NOT NULL,
    valid_until        TIMESTAMPTZ,
    assignment_source  TEXT        NOT NULL,
    source_ref         TEXT,
    status             TEXT        NOT NULL,
    scope_org_unit_id  UUID,
    justification      TEXT,
    granted_by         UUID        NOT NULL,
    revoked_at         TIMESTAMPTZ,
    revoked_by         UUID,
    revoke_reason      TEXT,
    version            BIGINT      NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    created_by         UUID,
    updated_at         TIMESTAMPTZ NOT NULL,
    updated_by         UUID,
    CHECK (valid_until IS NULL OR valid_until > valid_from)
);
CREATE INDEX role_assignment_identity_idx ON authz.role_assignment (tenant_id, identity_id, status);
CREATE INDEX role_assignment_role_idx ON authz.role_assignment (tenant_id, role_id, status);
CREATE INDEX role_assignment_expiry_idx ON authz.role_assignment (valid_until) WHERE status = 'ACTIVE';

CREATE TABLE authz.sod_rule (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID        NOT NULL,
    name                TEXT        NOT NULL,
    description         TEXT,
    role_a_id           UUID        NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    role_b_id           UUID        NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    severity            TEXT        NOT NULL,
    mitigation_allowed  BOOLEAN     NOT NULL DEFAULT false,
    active              BOOLEAN     NOT NULL DEFAULT true,
    version             BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    created_by          UUID,
    updated_at          TIMESTAMPTZ NOT NULL,
    updated_by          UUID,
    UNIQUE (tenant_id, name),
    CHECK (role_a_id <> role_b_id)
);

CREATE TABLE authz.sod_exception (
    id             UUID PRIMARY KEY,
    tenant_id      UUID        NOT NULL,
    identity_id    UUID        NOT NULL,
    rule_id        UUID        NOT NULL REFERENCES authz.sod_rule (id) ON DELETE CASCADE,
    justification  TEXT        NOT NULL,
    approved_by    UUID        NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    version        BIGINT      NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID,
    updated_at     TIMESTAMPTZ NOT NULL,
    updated_by     UUID
);
CREATE INDEX sod_exception_identity_idx ON authz.sod_exception (tenant_id, identity_id, rule_id);

CREATE TABLE authz.jit_eligibility (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID        NOT NULL,
    identity_id           UUID        NOT NULL,
    role_id               UUID        NOT NULL REFERENCES authz.role (id) ON DELETE CASCADE,
    max_duration_minutes  INT         NOT NULL,
    valid_until           TIMESTAMPTZ,
    version               BIGINT      NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    created_by            UUID,
    updated_at            TIMESTAMPTZ NOT NULL,
    updated_by            UUID,
    UNIQUE (tenant_id, identity_id, role_id)
);

CREATE TABLE authz.policy_document (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    name          TEXT        NOT NULL,
    doc_version   INT         NOT NULL,
    status        TEXT        NOT NULL,
    content       JSONB       NOT NULL,
    change_note   TEXT,
    activated_at  TIMESTAMPTZ,
    activated_by  UUID,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID,
    UNIQUE (tenant_id, name, doc_version)
);
CREATE UNIQUE INDEX policy_document_one_active ON authz.policy_document (tenant_id, name) WHERE status = 'ACTIVE';
