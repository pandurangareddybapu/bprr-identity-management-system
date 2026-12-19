CREATE TABLE organization.org_unit (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID        NOT NULL,
    parent_id           UUID REFERENCES organization.org_unit (id),
    unit_type           TEXT        NOT NULL,
    name                TEXT        NOT NULL,
    code                TEXT        NOT NULL,
    cost_center         TEXT,
    manager_identity_id UUID,
    path                TEXT        NOT NULL,
    status              TEXT        NOT NULL DEFAULT 'ACTIVE',
    version             BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    created_by          UUID,
    updated_at          TIMESTAMPTZ NOT NULL,
    updated_by          UUID,
    UNIQUE (tenant_id, code)
);
CREATE INDEX org_unit_parent_idx ON organization.org_unit (tenant_id, parent_id);
CREATE INDEX org_unit_path_idx ON organization.org_unit (tenant_id, path text_pattern_ops);

CREATE TABLE organization.location (
    id          UUID PRIMARY KEY,
    tenant_id   UUID        NOT NULL,
    code        TEXT        NOT NULL,
    name        TEXT        NOT NULL,
    country     TEXT        NOT NULL,
    region      TEXT,
    city        TEXT,
    timezone    TEXT        NOT NULL,
    active      BOOLEAN     NOT NULL DEFAULT true,
    version     BIGINT      NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    created_by  UUID,
    updated_at  TIMESTAMPTZ NOT NULL,
    updated_by  UUID,
    UNIQUE (tenant_id, code)
);

CREATE TABLE organization.job_role (
    id          UUID PRIMARY KEY,
    tenant_id   UUID        NOT NULL,
    code        TEXT        NOT NULL,
    title       TEXT        NOT NULL,
    job_family  TEXT,
    active      BOOLEAN     NOT NULL DEFAULT true,
    version     BIGINT      NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    created_by  UUID,
    updated_at  TIMESTAMPTZ NOT NULL,
    updated_by  UUID,
    UNIQUE (tenant_id, code)
);

CREATE TABLE lifecycle.employment (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID        NOT NULL,
    identity_id           UUID        NOT NULL,
    employee_number       TEXT        NOT NULL,
    worker_type           TEXT        NOT NULL,
    org_unit_id           UUID,
    location_id           UUID,
    job_role_id           UUID,
    manager_identity_id   UUID,
    sponsor_identity_id   UUID,
    start_date            DATE        NOT NULL,
    end_date              DATE,
    status                TEXT        NOT NULL,
    hr_source             TEXT,
    hr_record_hash        TEXT,
    version               BIGINT      NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    created_by            UUID,
    updated_at            TIMESTAMPTZ NOT NULL,
    updated_by            UUID,
    UNIQUE (tenant_id, employee_number),
    UNIQUE (tenant_id, identity_id),
    CHECK (end_date IS NULL OR end_date >= start_date)
);
CREATE INDEX employment_dates_idx ON lifecycle.employment (tenant_id, status, start_date, end_date);
CREATE INDEX employment_manager_idx ON lifecycle.employment (tenant_id, manager_identity_id);

CREATE TABLE lifecycle.lifecycle_event (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    identity_id   UUID        NOT NULL,
    event_type    TEXT        NOT NULL,
    effective_on  DATE        NOT NULL,
    details       JSONB       NOT NULL DEFAULT '{}'::jsonb,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID
);
CREATE INDEX lifecycle_event_identity_idx ON lifecycle.lifecycle_event (tenant_id, identity_id, created_at DESC);

CREATE TABLE lifecycle.birthright_rule (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    name          TEXT        NOT NULL,
    worker_type   TEXT,
    org_unit_id   UUID,
    include_sub_units BOOLEAN NOT NULL DEFAULT true,
    job_role_id   UUID,
    location_id   UUID,
    role_id       UUID        NOT NULL,
    active        BOOLEAN     NOT NULL DEFAULT true,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID,
    UNIQUE (tenant_id, name)
);
