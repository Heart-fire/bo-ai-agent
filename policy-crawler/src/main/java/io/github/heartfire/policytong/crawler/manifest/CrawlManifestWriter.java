package io.github.heartfire.policytong.crawler.manifest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.crawler.storage.CrawlObjectStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** 把抓取结果写成 Capture Manifest v2（JSONL）与批次统计 batch.json。 */
public final class CrawlManifestWriter {
    private final CrawlObjectStore store;
    private final ObjectMapper mapper;

    public CrawlManifestWriter(CrawlObjectStore store) {
        this(store, new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL));
    }

    public CrawlManifestWriter(CrawlObjectStore store, ObjectMapper mapper) {
        if (store == null) throw new IllegalArgumentException("对象存储不能为空");
        this.store = store;
        this.mapper = mapper;
    }

    public String manifestKey(String sourceId, String batchId) {
        return "capture/" + segment(sourceId) + "/" + segment(batchId) + "/manifest.jsonl";
    }

    public String batchKey(String sourceId, String batchId) {
        return "capture/" + segment(sourceId) + "/" + segment(batchId) + "/batch.json";
    }

    public String changesKey(String sourceId, String batchId) {
        return "capture/" + segment(sourceId) + "/" + segment(batchId) + "/changes.json";
    }

    public String writeManifest(String sourceId, String batchId, List<CaptureManifestV2.Entry> entries)
            throws IOException {
        StringBuilder lines = new StringBuilder();
        for (CaptureManifestV2.Entry entry : entries) {
            lines.append(mapper.writeValueAsString(entry)).append('\n');
        }
        String key = manifestKey(sourceId, batchId);
        store.put(key, lines.toString().getBytes(StandardCharsets.UTF_8), "application/x-ndjson; charset=utf-8");
        return key;
    }

    public String writeBatchSummary(CaptureManifestV2.BatchSummary summary) throws IOException {
        String key = batchKey(summary.source_id(), summary.batch_id());
        store.put(key, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(summary)
                .getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
        return key;
    }

    public String writeChangeSummary(CaptureManifestV2.ChangeSummary summary) throws IOException {
        String key = changesKey(summary.source_id(), summary.batch_id());
        store.put(key, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(summary)
                .getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
        return key;
    }

    private static String segment(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,100}")) {
            throw new IllegalArgumentException("来源或批次标识不符合要求：" + value);
        }
        return value;
    }
}
