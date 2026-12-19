CREATE TABLE application.application (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    name                 TEXT        NOT NULL,
    description          TEXT,
    owner_identity_id    UUID        NOT NULL,
    protocol             TEXT        NOT NULL,
    app_type             TEXT        NOT NULL,
    status               TEXT        NOT NULL,
    risk_tier            TEXT        NOT NULL DEFAULT 'MEDIUM',
    data_classification  TEXT        NOT NULL DEFAULT 'INTERNAL',
    home_url             TEXT,
    decommissioned_at    TIMESTAMPTZ,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID,
    UNIQUE (tenant_id, name)
);
CREATE INDEX application_owner_idx ON application.application (tenant_id, owner_identity_id);

CREATE TABLE application.application_client (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID        NOT NULL,
    application_id        UUID        NOT NULL REFERENCES application.application (id),
    external_client_id    TEXT        NOT NULL,
    keycloak_internal_id  TEXT        NOT NULL,
    client_type           TEXT        NOT NULL,
    redirect_uris         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    web_origins           JSONB       NOT NULL DEFAULT '[]'::jsonb,
    post_logout_uris      JSONB       NOT NULL DEFAULT '[]'::jsonb,
    service_identity_id   UUID,
    enabled               BOOLEAN     NOT NULL DEFAULT true,
    secret_rotated_at     TIMESTAMPTZ,
    version               BIGINT      NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    created_by            UUID,
    updated_at            TIMESTAMPTZ NOT NULL,
    updated_by            UUID,
    UNIQUE (tenant_id, external_client_id)
);

CREATE TABLE application.api_resource (
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    application_id   UUID        NOT NULL REFERENCES application.application (id),
    audience         TEXT        NOT NULL,
    description      TEXT,
    version          BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID,
    updated_at       TIMESTAMPTZ NOT NULL,
    updated_by       UUID,
    UNIQUE (tenant_id, audience)
);

CREATE TABLE application.api_scope (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID        NOT NULL,
    api_resource_id     UUID        NOT NULL REFERENCES application.api_resource (id) ON DELETE CASCADE,
    name                TEXT        NOT NULL,
    description         TEXT,
    keycloak_scope_id   TEXT        NOT NULL,
    version             BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    created_by          UUID,
    updated_at          TIMESTAMPTZ NOT NULL,
    updated_by          UUID,
    UNIQUE (tenant_id, name)
);

CREATE TABLE application.client_scope_grant (
    client_id   UUID NOT NULL REFERENCES application.application_client (id) ON DELETE CASCADE,
    scope_id    UUID NOT NULL REFERENCES application.api_scope (id) ON DELETE CASCADE,
    PRIMARY KEY (client_id, scope_id)
);

CREATE TABLE application.entitlement (
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL,
    application_id   UUID        NOT NULL REFERENCES application.application (id),
    external_key     TEXT        NOT NULL,
    display_name     TEXT        NOT NULL,
    description      TEXT,
    privileged       BOOLEAN     NOT NULL DEFAULT false,
    active           BOOLEAN     NOT NULL DEFAULT true,
    version          BIGINT      NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID,
    updated_at       TIMESTAMPTZ NOT NULL,
    updated_by       UUID,
    UNIQUE (tenant_id, application_id, external_key)
);
