-- 语料处理任务：解析（PARSE）与向量导入（VECTOR）两阶段独立后台任务，便于追踪进度与停止
CREATE TABLE IF NOT EXISTS policy_ingestion.t_corpus_pipeline_job (
    id UUID PRIMARY KEY,
    site_code TEXT NOT NULL,
    source_id TEXT NOT NULL,
    batch_id TEXT,
    crawl_run_id BIGINT,
    stage TEXT NOT NULL CHECK (stage IN ('PARSE', 'VECTOR')),
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED', 'STOPPED')),
    total INTEGER NOT NULL DEFAULT 0 CHECK (total >= 0),
    processed INTEGER NOT NULL DEFAULT 0 CHECK (processed >= 0),
    failed INTEGER NOT NULL DEFAULT 0 CHECK (failed >= 0),
    stop_requested BOOLEAN NOT NULL DEFAULT FALSE,
    message TEXT,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX IF NOT EXISTS idx_policy_pipeline_job_site
    ON policy_ingestion.t_corpus_pipeline_job (site_code, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_policy_pipeline_job_status
    ON policy_ingestion.t_corpus_pipeline_job (status);
