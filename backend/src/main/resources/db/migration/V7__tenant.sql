CREATE TABLE tenant.tenant (
    id                 UUID PRIMARY KEY,
    slug               TEXT        NOT NULL UNIQUE,
    name               TEXT        NOT NULL,
    realm              TEXT        NOT NULL UNIQUE,
    status             TEXT        NOT NULL,
    tenant_kind        TEXT        NOT NULL,
    primary_domain     TEXT,
    self_registration  BOOLEAN     NOT NULL DEFAULT false,
    default_identity_type TEXT     NOT NULL DEFAULT 'CUSTOMER',
    policy             JSONB       NOT NULL,
    branding           JSONB       NOT NULL DEFAULT '{}'::jsonb,
    admin_email        TEXT        NOT NULL,
    admin_given_name   TEXT,
    admin_family_name  TEXT,
    provisioning_error TEXT,
    suspended_reason   TEXT,
    version            BIGINT      NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    created_by         UUID,
    updated_at         TIMESTAMPTZ NOT NULL,
    updated_by         UUID
);

CREATE TABLE tenant.tenant_domain (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID        NOT NULL REFERENCES tenant.tenant (id) ON DELETE CASCADE,
    domain              TEXT        NOT NULL UNIQUE,
    verification_token  TEXT        NOT NULL,
    verified_at         TIMESTAMPTZ,
    version             BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    created_by          UUID,
    updated_at          TIMESTAMPTZ NOT NULL,
    updated_by          UUID
);
