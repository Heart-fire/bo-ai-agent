-- 站点管理：站点元数据落库，支持新增与编辑（不再写死在代码里）
CREATE TABLE IF NOT EXISTS policy_crawl.crawl_site (
    site_code TEXT PRIMARY KEY,
    source_id TEXT NOT NULL,
    site_type TEXT NOT NULL DEFAULT '市级',
    name TEXT NOT NULL,
    home_url TEXT NOT NULL DEFAULT '',
    list_url TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

INSERT INTO policy_crawl.crawl_site (site_code, source_id, site_type, name, home_url, list_url)
VALUES ('bjpolicy', 'beijing-gov-policy', '市级', '北京市政策文件',
        'https://www.beijing.gov.cn/', 'https://www.beijing.gov.cn/zhengce/ztfl/list')
ON CONFLICT (site_code) DO NOTHING;
