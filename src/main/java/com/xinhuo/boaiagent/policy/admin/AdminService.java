package com.xinhuo.boaiagent.policy.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import com.xinhuo.boaiagent.policy.document.CorpusFiles;
import com.xinhuo.boaiagent.policy.document.ObjectStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 管理后台数据资源查询：只读统计、知识库文档、采集快照与附件、MinIO 对象读取。 */
@Service
public class AdminService {
    public record ObjectRead(byte[] bytes, String contentType, String filename, boolean inline) { }

    private final JdbcTemplate jdbc;
    private final ObjectStore corpusStore;
    private final String endpoint;
    private final String consoleUrl;
    private final String bucket;
    private final String corpusPrefix;

    public AdminService(JdbcTemplate jdbc, @Qualifier("corpusObjectStore") ObjectStore corpusStore,
                        @Value("${policy.storage.minio-endpoint:http://127.0.0.1:9000}") String endpoint,
                        @Value("${policy.storage.minio-console-url:http://127.0.0.1:9001}") String consoleUrl,
                        @Value("${policy.storage.minio-bucket:policy-corpus}") String bucket,
                        @Value("${policy.storage.minio-corpus-prefix:corpus}") String corpusPrefix) {
        this.jdbc = jdbc;
        this.corpusStore = corpusStore;
        this.endpoint = endpoint;
        this.consoleUrl = consoleUrl;
        this.bucket = bucket;
        this.corpusPrefix = corpusPrefix;
    }

    public Map<String, Object> overview() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stats", stats());
        result.put("storage", storageInfo());
        result.put("documents", documents());
        result.put("captures", captures());
        return result;
    }

    private Map<String, Object> stats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("documents", count("SELECT count(*) FROM policy_corpus.t_policy_document"));
        stats.put("versions", count("SELECT count(*) FROM policy_corpus.t_policy_version"));
        stats.put("chunks", count("SELECT count(*) FROM policy_corpus.t_policy_chunk"));
        stats.put("embeddings", count("SELECT count(*) FROM policy_corpus.t_policy_embedding"));
        stats.put("captures", count("SELECT count(*) FROM policy_corpus.t_source_capture"));
        stats.put("indexedDocuments", count("SELECT count(*) FROM policy_corpus.t_document_index"));
        stats.put("users", count("SELECT count(*) FROM policy_auth.t_user"));
        stats.put("authEvents", count("SELECT count(*) FROM policy_auth.t_auth_event"));
        stats.put("conversations", count("SELECT count(*) FROM policy_chat.t_conversation"));
        stats.put("messages", count("SELECT count(*) FROM policy_chat.t_message"));
        stats.put("favoriteCollections", count("SELECT count(*) FROM policy_chat.t_favorite_collection"));
        stats.put("favoriteItems", count("SELECT count(*) FROM policy_chat.t_favorite_item"));
        stats.put("feedback", count("SELECT count(*) FROM policy_chat.t_feedback"));
        stats.put("ingestTasks", count("SELECT count(*) FROM policy_ingestion.t_policy_ingest_task"));
        return stats;
    }

    private long count(String sql) {
        try {
            Long value = jdbc.queryForObject(sql, Long.class);
            return value == null ? 0 : value;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private Map<String, Object> storageInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("endpoint", endpoint);
        info.put("consoleUrl", consoleUrl);
        info.put("bucket", bucket);
        info.put("corpusPrefix", corpusPrefix);
        info.put("objectPrefix", "minio://" + bucket + "/" + corpusPrefix);
        List<Map<String, Object>> objects = new ArrayList<>();
        long totalBytes = 0;
        boolean available = true;
        String error = null;
        try {
            for (ObjectStore.StoredObject item : corpusStore.list("")) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", item.key());
                row.put("size", item.size());
                row.put("downloadUrl", "/ai/admin/objects?key=" + encode(item.key()));
                objects.add(row);
                totalBytes += item.size();
            }
        } catch (IOException | RuntimeException e) {
            available = false;
            error = "MinIO 不可用或桶不存在";
        }
        info.put("available", available);
        info.put("error", error);
        info.put("objectCount", objects.size());
        info.put("totalBytes", totalBytes);
        info.put("objects", objects);
        return info;
    }

    private List<Map<String, Object>> documents() {
        try {
            return jdbc.query("""
                    SELECT v.title, d.source_id, COALESCE(s.manifest_entry->>'final_url', s.url) AS url,
                           s.status, s.batch_id, s.dataset_root,
                           COALESCE(s.manifest_entry->>'published_at_raw', '') AS published_at,
                           (SELECT count(*) FROM policy_corpus.t_policy_chunk c WHERE c.version_id=v.id) AS chunks
                    FROM policy_corpus.t_document_index i
                    JOIN policy_corpus.t_policy_version v ON v.id=i.version_id
                    JOIN policy_corpus.t_policy_document d ON d.id=v.document_id
                    JOIN policy_corpus.t_source_capture s ON s.id=i.capture_id
                    ORDER BY d.source_id, v.title
                    """, (rs, rowNum) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("title", rs.getString("title"));
                row.put("sourceId", rs.getString("source_id"));
                row.put("url", rs.getString("url"));
                row.put("status", rs.getString("status"));
                row.put("publishedAt", rs.getString("published_at"));
                row.put("chunks", rs.getInt("chunks"));
                row.put("batchId", rs.getString("batch_id"));
                row.put("datasetRoot", rs.getString("dataset_root"));
                return row;
            });
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private List<Map<String, Object>> captures() {
        List<Map<String, Object>> result = new ArrayList<>();
        try {
            jdbc.query("""
                    SELECT source_id, batch_id, url, observed_at, dataset_root, manifest_entry, status, error_message
                    FROM policy_corpus.t_source_capture ORDER BY observed_at DESC
                    """, rs -> {
                Map<String, Object> row = new LinkedHashMap<>();
                String datasetRoot = rs.getString("dataset_root");
                row.put("sourceId", rs.getString("source_id"));
                row.put("batchId", rs.getString("batch_id"));
                row.put("pageUrl", rs.getString("url"));
                row.put("status", rs.getString("status"));
                row.put("datasetRoot", datasetRoot);
                row.put("errorMessage", rs.getString("error_message"));
                java.sql.Timestamp observed = rs.getTimestamp("observed_at");
                row.put("observedAt", observed == null ? null : observed.toInstant().toString());
                JsonNode entry = null;
                try { entry = CorpusFiles.JSON.readTree(rs.getString("manifest_entry")); }
                catch (Exception ignored) { }
                row.put("title", entry == null ? "" : entry.path("title_raw").asText(""));
                if (entry != null) {
                    Map<String, Object> origin = new LinkedHashMap<>();
                    String rawPath = entry.path("raw_path").asText("");
                    boolean originAvailable = available(datasetRoot, rawPath);
                    origin.put("key", rawPath);
                    origin.put("contentType", entry.path("content_type").asText(""));
                    origin.put("size", entry.path("raw_bytes").asLong(0));
                    origin.put("sha256", entry.path("raw_sha256").asText(""));
                    origin.put("available", originAvailable);
                    origin.put("downloadUrl", originAvailable ? "/ai/admin/objects?key=" + encode(rawPath) : null);
                    row.put("origin", origin);
                    List<Map<String, Object>> attachments = new ArrayList<>();
                    for (JsonNode link : entry.path("links")) {
                        String linkPath = link.path("raw_path").asText("");
                        boolean linkAvailable = available(datasetRoot, linkPath);
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("url", link.path("url").asText(""));
                        item.put("contentType", link.path("content_type").asText(""));
                        item.put("downloadStatus", link.path("download_status").asText(""));
                        item.put("parseStatus", link.path("parse_status").asText(""));
                        item.put("anchorText", link.path("anchor_text").asText(""));
                        item.put("key", linkPath);
                        item.put("size", link.path("raw_bytes").asLong(0));
                        item.put("available", linkAvailable);
                        item.put("downloadUrl", linkAvailable ? "/ai/admin/objects?key=" + encode(linkPath) : null);
                        if (!linkAvailable && !linkPath.isBlank()) item.put("missingReason", "本地路径未迁移或文件缺失");
                        attachments.add(item);
                    }
                    row.put("attachments", attachments);
                } else {
                    row.put("origin", null);
                    row.put("attachments", List.of());
                }
                result.add(row);
            });
        } catch (RuntimeException e) {
            return List.of();
        }
        return result;
    }

    private boolean available(String datasetRoot, String key) {
        if (datasetRoot == null || !datasetRoot.startsWith("minio://") || key == null || key.isBlank()) return false;
        try { return corpusStore.exists(key); } catch (IOException | RuntimeException e) { return false; }
    }

    public ObjectRead readObject(String key, boolean download) {
        String safeKey;
        try { safeKey = CorpusFiles.normalizeKey(key); }
        catch (IllegalArgumentException e) { throw new AuthFailure(400, "INVALID_REQUEST", "对象键无效"); }
        byte[] bytes;
        try { bytes = corpusStore.get(safeKey); }
        catch (IOException | RuntimeException e) { throw new AuthFailure(404, "OBJECT_NOT_FOUND", "对象不存在或无法读取"); }
        ObjectMeta meta = findMeta(safeKey);
        String contentType = meta.contentType();
        String filename = meta.filename();
        boolean html = safeKey.toLowerCase(Locale.ROOT).endsWith(".html");
        String responseType = html ? "text/plain; charset=utf-8" : contentType;
        boolean inline = !download && (responseType.startsWith("image/") || html);
        return new ObjectRead(bytes, responseType, filename, inline);
    }

    private record ObjectMeta(String contentType, String filename) { }

    private ObjectMeta findMeta(String key) {
        try {
            List<ObjectMeta> found = jdbc.query("""
                    SELECT manifest_entry, url FROM policy_corpus.t_source_capture ORDER BY observed_at DESC
                    """, (rs, rowNum) -> {
                String pageUrl = rs.getString("url");
                JsonNode entry;
                try { entry = CorpusFiles.JSON.readTree(rs.getString("manifest_entry")); }
                catch (Exception ignored) { return null; }
                if (key.equals(entry.path("raw_path").asText(""))) {
                    return new ObjectMeta(entry.path("content_type").asText("application/octet-stream"),
                            filenameFromUrl(entry.path("final_url").asText(pageUrl), "document.html"));
                }
                for (JsonNode link : entry.path("links")) {
                    if (key.equals(link.path("raw_path").asText(""))) {
                        return new ObjectMeta(link.path("content_type").asText("application/octet-stream"),
                                filenameFromUrl(link.path("url").asText(""), "attachment"));
                    }
                }
                return null;
            });
            for (ObjectMeta meta : found) if (meta != null) return meta;
        } catch (Exception ignored) { }
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) return new ObjectMeta("text/plain; charset=utf-8", "document.html");
        if (lower.endsWith(".png")) return new ObjectMeta("image/png", "image.png");
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return new ObjectMeta("image/jpeg", "image.jpg");
        if (lower.endsWith(".pdf")) return new ObjectMeta("application/pdf", "document.pdf");
        if (lower.endsWith(".doc")) return new ObjectMeta("application/msword", "document.doc");
        if (lower.endsWith(".docx")) return new ObjectMeta("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "document.docx");
        return new ObjectMeta("application/octet-stream", "object.bin");
    }

    private static String filenameFromUrl(String url, String fallback) {
        if (url == null || url.isBlank()) return fallback;
        try {
            String path = URI.create(url).getPath();
            String name = path == null || path.isBlank() ? fallback : path.substring(path.lastIndexOf('/') + 1);
            name = URLDecoder.decode(name, StandardCharsets.UTF_8);
            return name.isBlank() ? fallback : name.replaceAll("[\\\\/\\r\\n\"]", "_");
        } catch (RuntimeException e) { return fallback; }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
