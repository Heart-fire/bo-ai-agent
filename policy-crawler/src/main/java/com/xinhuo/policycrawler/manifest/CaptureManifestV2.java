package com.xinhuo.policycrawler.manifest;

import java.util.List;
import java.util.Map;

/** Capture Manifest v2 契约：抓取侧产出，bo-ai-agent 只读消费，不共享数据库。 */
public final class CaptureManifestV2 {
    public static final String SCHEMA_VERSION = "2.0";

    private CaptureManifestV2() { }

    public record RawPage(String raw_path, String raw_sha256, long raw_bytes) { }

    public record StoredRef(String path, String sha256) { }

    public record Link(String attachment_id, String placeholder, String anchor_text, String url, String final_url,
                       String relation_hint, String content_type, String download_status, String raw_path,
                       String raw_sha256, Long raw_bytes, String downloaded_at, String error_message) { }

    public record Entry(String schema_version, String source_id, String batch_id, String external_id,
                        String url, String final_url, String fetched_at, Integer http_status, String content_type,
                        String title, String document_no, List<String> issuing_organs, String category,
                        String source, String written_time, String publish_time, String implementation_date,
                        String abolition_date, String validity_raw, String validity_status, String region,
                        String document_species, String content_md5, RawPage raw_page, StoredRef normalized_html,
                        StoredRef markdown, List<Link> links, Map<String, Object> extra) { }

    public record BatchSummary(String schema_version, String source_id, String batch_id, String site_code,
                               int target_limit, int total, int success, int failed, int skipped,
                               int attachment_count, String status, String started_at, String finished_at,
                               String manifest_key, String note) { }
}
