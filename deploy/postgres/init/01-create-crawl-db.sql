-- 首次初始化空数据目录时由 postgres 容器执行。
-- POSTGRES_DB 已创建 policy_agent_local；抓取服务使用独立库 policy_crawl（表结构由 policy-crawler 的 Flyway 迁移）。
CREATE DATABASE policy_crawl OWNER policy_dev;
