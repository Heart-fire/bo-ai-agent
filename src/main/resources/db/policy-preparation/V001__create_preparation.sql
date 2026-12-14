CREATE TABLE policy_preparation.t_preparation_draft (
    id UUID PRIMARY KEY,
    owner_hash CHAR(64) NOT NULL,
    state TEXT NOT NULL CHECK (state IN ('READY', 'NEEDS_INPUT', 'NEEDS_EVIDENCE', 'NEEDS_REVIEW')),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    payload_hash CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp() + INTERVAL '24 hours',
    UNIQUE (id, owner_hash)
);
CREATE INDEX idx_preparation_draft_owner ON policy_preparation.t_preparation_draft(owner_hash, created_at DESC);

CREATE TABLE policy_preparation.t_preparation_task (
    id UUID PRIMARY KEY,
    owner_hash CHAR(64) NOT NULL,
    draft_id UUID NOT NULL UNIQUE,
    operation_key VARCHAR(100) NOT NULL,
    confirmed_hash CHAR(64) NOT NULL,
    uncertainty_acknowledged BOOLEAN NOT NULL CHECK (uncertainty_acknowledged),
    confirmed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    prepared_items INTEGER[] NOT NULL DEFAULT '{}',
    revision INTEGER NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (owner_hash, operation_key),
    FOREIGN KEY (draft_id, owner_hash) REFERENCES policy_preparation.t_preparation_draft(id, owner_hash)
);
CREATE INDEX idx_preparation_task_owner ON policy_preparation.t_preparation_task(owner_hash, confirmed_at DESC, id);
COMMENT ON TABLE policy_preparation.t_preparation_draft IS '服务端生成的不可变清单草稿与证据快照';
COMMENT ON TABLE policy_preparation.t_preparation_task IS '用户明确确认的个人准备任务，不代表官方提交';
