CREATE TABLE policy_ingestion.t_policy_ingest_task (
    id UUID PRIMARY KEY,
    task_type TEXT NOT NULL CHECK (task_type = 'VALIDATE_MANIFEST'),
    operation_key VARCHAR(200) NOT NULL CHECK (length(trim(operation_key)) > 0),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    payload_hash CHAR(64) NOT NULL CHECK (payload_hash ~ '^[0-9a-f]{64}$'),
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'RUNNING', 'RETRY_WAIT', 'SUCCEEDED', 'REJECTED', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts INTEGER NOT NULL CHECK (max_attempts BETWEEN 1 AND 10 AND attempts <= max_attempts),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    result JSONB,
    last_error_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_policy_ingest_operation UNIQUE (task_type, operation_key),
    CONSTRAINT ck_policy_ingest_lease CHECK (
        (status = 'RUNNING' AND lease_token IS NOT NULL AND lease_expires_at IS NOT NULL)
        OR (status <> 'RUNNING' AND lease_token IS NULL AND lease_expires_at IS NULL)
    )
);

CREATE INDEX idx_policy_ingest_ready
    ON policy_ingestion.t_policy_ingest_task (next_attempt_at, created_at, id)
    WHERE status IN ('PENDING', 'RETRY_WAIT');

CREATE INDEX idx_policy_ingest_expired
    ON policy_ingestion.t_policy_ingest_task (lease_expires_at, id)
    WHERE status = 'RUNNING';
