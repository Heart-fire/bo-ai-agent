-- 调度与资源控制配置（单行表，id 固定为 1）
CREATE TABLE policy_crawl.crawl_schedule_config (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    scheduled_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    schedule_time TEXT NOT NULL DEFAULT '00:00' CHECK (schedule_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
    full_crawl_pages INTEGER NOT NULL DEFAULT 7 CHECK (full_crawl_pages BETWEEN 1 AND 666),
    vector_auto_trigger BOOLEAN NOT NULL DEFAULT FALSE,
    max_concurrent_runs INTEGER NOT NULL DEFAULT 2 CHECK (max_concurrent_runs BETWEEN 1 AND 8),
    request_interval_ms INTEGER NOT NULL DEFAULT 200 CHECK (request_interval_ms BETWEEN 0 AND 60000),
    last_scheduled_date DATE,
    last_scheduled_run_id BIGINT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
INSERT INTO policy_crawl.crawl_schedule_config (id) VALUES (1);

COMMENT ON TABLE policy_crawl.crawl_schedule_config IS '抓取调度与资源控制配置：定时全量抓取、跑完自动触发向量、并发与请求间隔';
COMMENT ON COLUMN policy_crawl.crawl_schedule_config.full_crawl_pages IS '定时全量抓取页数，每页约 15 条，默认 7 页约 100 条';
COMMENT ON COLUMN policy_crawl.crawl_schedule_config.request_interval_ms IS '抓取请求间隔（毫秒），运行中实时生效';

-- 批次向量触发状态
ALTER TABLE policy_crawl.crawl_run
    ADD COLUMN vector_status TEXT NOT NULL DEFAULT 'NONE'
        CHECK (vector_status IN ('NONE', 'TRIGGERING', 'SUCCESS', 'FAILED')),
    ADD COLUMN vector_error TEXT,
    ADD COLUMN vector_triggered_at TIMESTAMPTZ;

COMMENT ON COLUMN policy_crawl.crawl_run.vector_status IS '向量入库状态：NONE 未触发 / TRIGGERING 触发中 / SUCCESS 成功 / FAILED 失败';
