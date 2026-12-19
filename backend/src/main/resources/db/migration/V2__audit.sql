CREATE TABLE audit.audit_event (
    id             UUID PRIMARY KEY,
    tenant_id      UUID        NOT NULL,
    sequence_no    BIGINT      NOT NULL,
    occurred_at    TIMESTAMPTZ NOT NULL,
    actor_id       UUID        NOT NULL,
    actor_type     TEXT        NOT NULL,
    subject_id     UUID,
    action         TEXT        NOT NULL,
    resource_type  TEXT        NOT NULL,
    resource_id    TEXT,
    outcome        TEXT        NOT NULL,
    reason         TEXT,
    correlation_id TEXT        NOT NULL,
    source         TEXT        NOT NULL,
    client_ip      TEXT,
    user_agent     TEXT,
    details        JSONB       NOT NULL DEFAULT '{}'::jsonb,
    prev_hash      TEXT        NOT NULL,
    hash           TEXT        NOT NULL,
    UNIQUE (tenant_id, sequence_no)
);
CREATE INDEX audit_event_tenant_time_idx ON audit.audit_event (tenant_id, occurred_at DESC);
CREATE INDEX audit_event_subject_idx ON audit.audit_event (tenant_id, subject_id, occurred_at DESC);
CREATE INDEX audit_event_actor_idx ON audit.audit_event (tenant_id, actor_id, occurred_at DESC);
CREATE INDEX audit_event_action_idx ON audit.audit_event (tenant_id, action, occurred_at DESC);

-- Retention checkpoint: chain verification restarts from the last purged event's hash.
CREATE TABLE audit.chain_checkpoint (
    tenant_id       UUID PRIMARY KEY,
    last_sequence   BIGINT      NOT NULL,
    last_hash       TEXT        NOT NULL,
    purged_at       TIMESTAMPTZ NOT NULL
);

-- Append-only enforcement: updates are always rejected; deletes only by the retention job in the same
-- transaction that writes a checkpoint (it sets iam.audit_purge locally).
CREATE FUNCTION audit.reject_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' AND current_setting('iam.audit_purge', true) = 'on' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'audit events are append-only';
END;
$$;
CREATE TRIGGER audit_event_append_only BEFORE UPDATE OR DELETE ON audit.audit_event
    FOR EACH ROW EXECUTE FUNCTION audit.reject_mutation();
CREATE TRIGGER audit_event_no_truncate BEFORE TRUNCATE ON audit.audit_event
    FOR EACH STATEMENT EXECUTE FUNCTION audit.reject_mutation();
