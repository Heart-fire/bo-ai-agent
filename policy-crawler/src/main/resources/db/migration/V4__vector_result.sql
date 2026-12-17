-- 后台向量更新返回的发布核验结果：目标条目、实际发布状态与失败原因
ALTER TABLE policy_crawl.crawl_run
    ADD COLUMN vector_result JSONB;

COMMENT ON COLUMN policy_crawl.crawl_run.vector_result IS '最近一次向量更新的发布核验结果（publication/publicationSummary），未触发或旧数据为空';
