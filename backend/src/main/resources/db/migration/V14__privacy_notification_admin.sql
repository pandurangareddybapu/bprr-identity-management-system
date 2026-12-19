CREATE TABLE privacy.consent_purpose (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    purpose_key   TEXT        NOT NULL,
    purpose_version INT       NOT NULL,
    title         TEXT        NOT NULL,
    description   TEXT        NOT NULL,
    legal_basis   TEXT        NOT NULL,
    required      BOOLEAN     NOT NULL DEFAULT false,
    active        BOOLEAN     NOT NULL DEFAULT true,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID,
    UNIQUE (tenant_id, purpose_key, purpose_version)
);

CREATE TABLE privacy.consent (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    identity_id   UUID        NOT NULL,
    purpose_key   TEXT        NOT NULL,
    purpose_version INT       NOT NULL,
    status        TEXT        NOT NULL,
    source        TEXT        NOT NULL,
    recorded_at   TIMESTAMPTZ NOT NULL,
    ip_address    TEXT
);
CREATE INDEX consent_identity_idx ON privacy.consent (tenant_id, identity_id, purpose_key, recorded_at DESC);

CREATE TABLE privacy.data_subject_request (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID        NOT NULL,
    identity_id          UUID        NOT NULL,
    request_type         TEXT        NOT NULL,
    status               TEXT        NOT NULL,
    details              TEXT,
    due_at               TIMESTAMPTZ NOT NULL,
    approval_process_id  UUID,
    export_data          JSONB,
    handled_by           UUID,
    completed_at         TIMESTAMPTZ,
    rejection_reason     TEXT,
    version              BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    created_by           UUID,
    updated_at           TIMESTAMPTZ NOT NULL,
    updated_by           UUID
);
CREATE INDEX dsr_status_idx ON privacy.data_subject_request (tenant_id, status, due_at);

CREATE TABLE notification.template (
    id            UUID PRIMARY KEY,
    tenant_id     UUID,
    template_key  TEXT        NOT NULL,
    locale        TEXT        NOT NULL,
    channel       TEXT        NOT NULL,
    subject       TEXT,
    body          TEXT        NOT NULL,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID
);
CREATE UNIQUE INDEX template_unique ON notification.template
    (COALESCE(tenant_id, '00000000-0000-0000-0000-000000000000'::uuid), template_key, locale, channel);

CREATE TABLE notification.notification (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID        NOT NULL,
    recipient_id          UUID        NOT NULL,
    channel               TEXT        NOT NULL,
    template_key          TEXT        NOT NULL,
    subject               TEXT,
    body                  TEXT        NOT NULL,
    link                  TEXT,
    status                TEXT        NOT NULL,
    attempts              INT         NOT NULL DEFAULT 0,
    next_attempt_at       TIMESTAMPTZ NOT NULL,
    provider_message_id   TEXT,
    last_error            TEXT,
    read_at               TIMESTAMPTZ,
    sent_at               TIMESTAMPTZ,
    dedupe_key            TEXT,
    version               BIGINT      NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    created_by            UUID,
    updated_at            TIMESTAMPTZ NOT NULL,
    updated_by            UUID
);
CREATE INDEX notification_recipient_idx ON notification.notification (tenant_id, recipient_id, channel, created_at DESC);
CREATE INDEX notification_due_idx ON notification.notification (status, next_attempt_at);
CREATE UNIQUE INDEX notification_dedupe ON notification.notification (tenant_id, dedupe_key, channel)
    WHERE dedupe_key IS NOT NULL;

CREATE TABLE admin.feature_flag (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    flag_key      TEXT        NOT NULL,
    enabled       BOOLEAN     NOT NULL,
    description   TEXT,
    version       BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    created_by    UUID,
    updated_at    TIMESTAMPTZ NOT NULL,
    updated_by    UUID,
    UNIQUE (tenant_id, flag_key)
);

-- Platform default notification templates (tenants may override per locale). {{name}} placeholders are
-- HTML-escaped when rendered for email.
INSERT INTO notification.template (id, tenant_id, template_key, locale, channel, subject, body, version, created_at, updated_at) VALUES
 ('01890000-0000-7000-8000-000000000001', NULL, 'approval.assigned', 'en', 'EMAIL', 'Approval needed: {{title}}',
  '<p>Hello {{recipientName}},</p><p>An approval is waiting for you: <strong>{{title}}</strong>.</p><p>Please decide by {{dueAt}}.</p><p><a href="{{link}}">Open your approvals</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000002', NULL, 'approval.assigned', 'en', 'IN_APP', NULL, 'Approval needed: {{title}} (due {{dueAt}})', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000003', NULL, 'approval.reminder', 'en', 'EMAIL', 'Reminder: approval overdue - {{title}}',
  '<p>Hello {{recipientName}},</p><p>The approval <strong>{{title}}</strong> was due {{dueAt}}. It will be escalated if not decided.</p><p><a href="{{link}}">Open your approvals</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000004', NULL, 'access_request.decided', 'en', 'EMAIL', 'Your access request was {{status}}',
  '<p>Hello {{recipientName}},</p><p>Access request {{requestId}} is now <strong>{{status}}</strong>.</p><p>{{comment}}</p><p><a href="{{link}}">View request</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000005', NULL, 'access_request.decided', 'en', 'IN_APP', NULL, 'Access request {{status}}: {{comment}}', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000006', NULL, 'review.assigned', 'en', 'EMAIL', 'Access review: {{name}}',
  '<p>Hello {{recipientName}},</p><p>You have {{items}} access assignments to review in <strong>{{name}}</strong> by {{dueAt}}. Unreviewed access may be removed automatically.</p><p><a href="{{link}}">Start reviewing</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000007', NULL, 'review.assigned', 'en', 'IN_APP', NULL, '{{items}} access items to review in {{name}} (due {{dueAt}})', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000008', NULL, 'risk.alert', 'en', 'EMAIL', '[{{severity}}] Security alert: {{title}}',
  '<p>A {{severity}} security alert was raised: <strong>{{title}}</strong>.</p><p><a href="{{link}}">Investigate</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-000000000009', NULL, 'risk.alert', 'en', 'IN_APP', NULL, '[{{severity}}] {{title}}', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000a', NULL, 'risk.alert', 'en', 'SMS', NULL, 'BPRR security alert [{{severity}}]: {{title}}', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000b', NULL, 'privileged.activated', 'en', 'EMAIL', 'Privileged access activated',
  '<p>Privileged role elevation was activated for {{subjectName}} until {{expiresAt}} (emergency: {{emergency}}).</p><p>If this was not expected, revoke it immediately.</p><p><a href="{{link}}">Review</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000c', NULL, 'engagement.ending', 'en', 'EMAIL', 'Access ending soon for {{subjectName}}',
  '<p>The engagement of {{subjectName}} ends on {{endDate}}. Extend it in the workforce portal if access is still required.</p><p><a href="{{link}}">Open workforce</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000d', NULL, 'client.secret_rotation', 'en', 'EMAIL', 'Rotate client secret for {{clientId}}',
  '<p>The client secret for <strong>{{clientId}}</strong> is {{ageDays}} days old. Rotate it in the developer portal.</p><p><a href="{{link}}">Open application</a></p>', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000e', NULL, 'provisioning.dead', 'en', 'IN_APP', NULL, 'Provisioning job {{jobId}} failed permanently: {{error}}', 0, now(), now()),
 ('01890000-0000-7000-8000-00000000000f', NULL, 'governance.finding', 'en', 'IN_APP', NULL, '[{{severity}}] Governance finding: {{summary}}', 0, now(), now());
