ALTER TABLE policy_ingestion.t_policy_ingest_task
    DROP CONSTRAINT IF EXISTS t_policy_ingest_task_task_type_check;

ALTER TABLE policy_ingestion.t_policy_ingest_task
    ADD CONSTRAINT t_policy_ingest_task_task_type_check
    CHECK (task_type IN ('VALIDATE_MANIFEST', 'PARSE_ATTACHMENT'));

CREATE INDEX idx_policy_ingest_type_ready
    ON policy_ingestion.t_policy_ingest_task (task_type, next_attempt_at, created_at, id)
    WHERE status IN ('PENDING', 'RETRY_WAIT');
