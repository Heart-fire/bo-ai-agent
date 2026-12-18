package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 解析 policy-crawler 写出的 changes.json（schema 1.0），得到本批需要入库的 NEW/CHANGED 条目。 */
public record PolicyUpdatePlan(String sourceId, String batchId, String manifestKey,
                               int newCount, int changedCount, int unchangedCount, List<Item> items) {

    public static final String SCHEMA_VERSION = "1.0";

    public record Item(String externalId, String url, String title, String documentNo, String changeType,
                       String contentMd5, List<String> changedFields) { }

    public Set<String> targetExternalIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Item item : items) {
            if (("NEW".equals(item.changeType()) || "CHANGED".equals(item.changeType()))
                    && !item.externalId().isBlank()) {
                ids.add(item.externalId());
            }
        }
        return Set.copyOf(ids);
    }

    public static PolicyUpdatePlan parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("changes.json 为空");
        JsonNode root = CorpusFiles.JSON.readTree(bytes);
        if (!SCHEMA_VERSION.equals(root.path("schema_version").asText(""))) {
            throw new IllegalArgumentException("仅支持 1.0 版 changes.json");
        }
        String sourceId = required(root, "source_id");
        String batchId = required(root, "batch_id");
        String manifestKey = required(root, "manifest_key");
        JsonNode itemsNode = root.path("items");
        if (!itemsNode.isArray()) throw new IllegalArgumentException("changes.json 缺少 items 数组");
        List<Item> items = new ArrayList<>();
        int derivedNew = 0, derivedChanged = 0, derivedUnchanged = 0;
        for (JsonNode node : itemsNode) {
            String externalId = node.path("external_id").asText("").trim();
            if (externalId.isBlank()) throw new IllegalArgumentException("changes.json 条目缺少 external_id");
            String changeType = node.path("change_type").asText("").trim();
            if (!Set.of("NEW", "CHANGED", "UNCHANGED").contains(changeType)) {
                throw new IllegalArgumentException("changes.json 条目变更类型非法：" + changeType);
            }
            switch (changeType) {
                case "NEW" -> derivedNew++;
                case "CHANGED" -> derivedChanged++;
                default -> derivedUnchanged++;
            }
            List<String> changedFields = new ArrayList<>();
            JsonNode fields = node.path("changed_fields");
            if (fields.isArray()) {
                for (JsonNode field : fields) if (field.isTextual() && !field.asText().isBlank()) changedFields.add(field.asText());
            }
            items.add(new Item(externalId, node.path("url").asText(""), node.path("title").asText(""),
                    node.path("document_no").asText(""), changeType, node.path("content_md5").asText(""),
                    List.copyOf(changedFields)));
        }
        int newCount = count(root, "new_count", derivedNew);
        int changedCount = count(root, "changed_count", derivedChanged);
        int unchangedCount = count(root, "unchanged_count", derivedUnchanged);
        return new PolicyUpdatePlan(sourceId, batchId, manifestKey, newCount, changedCount, unchangedCount,
                List.copyOf(items));
    }

    private static String required(JsonNode root, String field) {
        String value = root.path(field).asText("").trim();
        if (value.isBlank()) throw new IllegalArgumentException("changes.json 缺少字段：" + field);
        return value;
    }

    private static int count(JsonNode root, String field, int derived) {
        JsonNode node = root.path(field);
        if (!node.isIntegralNumber() || node.asInt() < 0) return derived;
        return node.asInt();
    }
}
