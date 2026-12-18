package io.github.heartfire.policytong.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.crawler.manifest.CaptureManifestV2;
import io.github.heartfire.policytong.crawler.manifest.CrawlArtifacts;
import io.github.heartfire.policytong.crawler.manifest.CrawlManifestWriter;
import io.github.heartfire.policytong.crawler.storage.LocalCrawlObjectStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ManifestAndStorageTest {
    @TempDir Path root;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void writesManifestJsonlAndBatchSummaryWithBeijingFields() throws Exception {
        var store = new LocalCrawlObjectStore(root.resolve("store"));
        var artifacts = new CrawlArtifacts(store);
        byte[] page = "<html><body>北京市政策正文</body></html>".getBytes(StandardCharsets.UTF_8);
        byte[] doc = "%PDF-attachment".getBytes(StandardCharsets.UTF_8);
        var rawPage = artifacts.putRawPage(page);
        var rawDoc = artifacts.putRawFile(doc);
        var normalizedHtml = artifacts.putNormalizedHtml("beijing-gov-policy", "bj-latest100-001", "4400940", page);
        var markdown = artifacts.putMarkdown("beijing-gov-policy", "bj-latest100-001", "4400940",
                "# 标题\n".getBytes(StandardCharsets.UTF_8));

        assertEquals("raw/pages/" + rawPage.sha256() + ".html", rawPage.key());
        assertEquals("raw/files/" + rawDoc.sha256() + ".bin", rawDoc.key());
        assertEquals("normalized/beijing-gov-policy/bj-latest100-001/4400940.html", normalizedHtml.key());
        assertEquals("normalized/beijing-gov-policy/bj-latest100-001/4400940.md", markdown.key());

        var entry = new CaptureManifestV2.Entry(
                CaptureManifestV2.SCHEMA_VERSION, "beijing-gov-policy", "bj-latest100-001", "4400940",
                "https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260105_4400940.html",
                "https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260105_4400940.html",
                "2026-12-15T10:00:00+08:00", 200, "text/html; charset=utf-8", "北京市测试政策",
                "京政发〔2026〕1号", List.of("北京市人民政府"), "综合政务", "北京市人民政府",
                "2026-01-01", "2026-01-05", "2026-02-01", "", "现行有效", "VALID", "北京市", "通知",
                CrawlArtifacts.sha256(page), new CaptureManifestV2.RawPage(rawPage.key(), rawPage.sha256(), rawPage.size()),
                new CaptureManifestV2.StoredRef(normalizedHtml.key(), normalizedHtml.sha256()),
                new CaptureManifestV2.StoredRef(markdown.key(), markdown.sha256()),
                List.of(new CaptureManifestV2.Link("att-1", "{{attachment:" + rawDoc.sha256() + "}}",
                        "附件：补贴标准", "https://www.beijing.gov.cn/P020.doc", "https://www.beijing.gov.cn/P020.doc",
                        "annex", "application/msword", "success", rawDoc.key(), rawDoc.sha256(), rawDoc.size(),
                        "2026-12-15T10:00:01+08:00", null)),
                Map.of());
        var writer = new CrawlManifestWriter(store);
        String manifestKey = writer.writeManifest("beijing-gov-policy", "bj-latest100-001", List.of(entry));
        String batchKey = writer.writeBatchSummary(new CaptureManifestV2.BatchSummary(
                "2.0", "beijing-gov-policy", "bj-latest100-001", "bjpolicy", 100, 1, 1, 0, 0, 1,
                "SUCCESS", "2026-12-15T10:00:00+08:00", "2026-12-15T10:00:10+08:00", manifestKey, null));

        assertEquals("capture/beijing-gov-policy/bj-latest100-001/manifest.jsonl", manifestKey);
        assertEquals("capture/beijing-gov-policy/bj-latest100-001/batch.json", batchKey);
        String line = new String(store.get(manifestKey), StandardCharsets.UTF_8).strip();
        JsonNode parsed = mapper.readTree(line);
        assertEquals("2.0", parsed.path("schema_version").asText());
        assertEquals("4400940", parsed.path("external_id").asText());
        assertEquals("京政发〔2026〕1号", parsed.path("document_no").asText());
        assertEquals("VALID", parsed.path("validity_status").asText());
        assertEquals("raw/files/" + rawDoc.sha256() + ".bin", parsed.path("links").get(0).path("raw_path").asText());
        assertEquals("annex", parsed.path("links").get(0).path("relation_hint").asText());
        assertFalse(parsed.path("links").get(0).has("error_message"));
        JsonNode batch = mapper.readTree(store.get(batchKey));
        assertEquals(1, batch.path("total").asInt());
        assertEquals("SUCCESS", batch.path("status").asText());
    }

    @Test
    void rejectsUnsafeKeysAndInvalidIdentifiers() throws Exception {
        var store = new LocalCrawlObjectStore(root.resolve("store2"));
        assertThrows(IllegalArgumentException.class, () -> store.put("../escape.txt", new byte[]{1}, "text/plain"));
        var writer = new CrawlManifestWriter(store, mapper);
        assertThrows(IllegalArgumentException.class, () -> writer.manifestKey("bad/source", "batch"));
        assertThrows(IllegalArgumentException.class, () -> writer.manifestKey("good", "bad batch"));
    }

    @Test
    void writesChangeSummaryAlongsideManifest() throws Exception {
        var store = new LocalCrawlObjectStore(root.resolve("store3"));
        var writer = new CrawlManifestWriter(store, mapper);
        var item = new CaptureManifestV2.ChangedItem("4400940",
                "https://www.beijing.gov.cn/zhengce/zhengcefagui/202601/t20260105_4400940.html",
                "北京市测试政策", "京政发〔2026〕1号", "2026-01-05", "CHANGED", "a".repeat(64),
                List.of("contentMd5", "title"));
        var summary = new CaptureManifestV2.ChangeSummary(CaptureManifestV2.CHANGE_SCHEMA_VERSION,
                "beijing-gov-policy", "bj-change-002", "bjpolicy",
                "capture/beijing-gov-policy/bj-change-002/manifest.jsonl", "2026-12-16T10:00:00+08:00",
                0, 1, 1, List.of(item));
        String key = writer.writeChangeSummary(summary);
        assertEquals("capture/beijing-gov-policy/bj-change-002/changes.json", key);
        assertEquals(key, writer.changesKey("beijing-gov-policy", "bj-change-002"));
        JsonNode parsed = mapper.readTree(store.get(key));
        assertEquals("1.0", parsed.path("schema_version").asText());
        assertEquals(1, parsed.path("changed_count").asInt());
        assertEquals(1, parsed.path("unchanged_count").asInt());
        assertEquals(1, parsed.path("items").size());
        assertEquals("CHANGED", parsed.path("items").get(0).path("change_type").asText());
        assertEquals("contentMd5", parsed.path("items").get(0).path("changed_fields").get(0).asText());
    }
}
