-- 采集清单入库：批次汇总与逐条清单元数据存数据库，不再每次写 MinIO manifest/changes 文件
CREATE TABLE IF NOT EXISTS policy_crawl.t_capture_manifest (
    source_id text NOT NULL,
    batch_id text NOT NULL,
    site_code text NOT NULL,
    schema_version text NOT NULL DEFAULT '2.0',
    target_limit integer NOT NULL DEFAULT 0,
    total integer NOT NULL DEFAULT 0,
    success integer NOT NULL DEFAULT 0,
    failed integer NOT NULL DEFAULT 0,
    skipped integer NOT NULL DEFAULT 0,
    attachment_count integer NOT NULL DEFAULT 0,
    new_count integer NOT NULL DEFAULT 0,
    changed_count integer NOT NULL DEFAULT 0,
    unchanged_count integer NOT NULL DEFAULT 0,
    status text NOT NULL,
    generated_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (source_id, batch_id)
);

CREATE TABLE IF NOT EXISTS policy_crawl.t_capture_manifest_entry (
    id bigserial PRIMARY KEY,
    source_id text NOT NULL,
    batch_id text NOT NULL,
    site_code text NOT NULL,
    external_id text,
    url text NOT NULL,
    title text,
    document_no text,
    publish_time date,
    content_md5 text,
    change_type text NOT NULL DEFAULT 'UNCHANGED',
    changed_fields jsonb NOT NULL DEFAULT '[]'::jsonb,
    entry_json jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (source_id, batch_id, url)
);

CREATE INDEX IF NOT EXISTS idx_capture_manifest_entry_batch
    ON policy_crawl.t_capture_manifest_entry (source_id, batch_id);
