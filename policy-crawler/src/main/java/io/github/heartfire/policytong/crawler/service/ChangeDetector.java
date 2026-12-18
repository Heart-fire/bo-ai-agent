package io.github.heartfire.policytong.crawler.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.crawler.domain.CrawlModels;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** 变更判定：以元数据 + 正文 contentMd5 + 附件指纹作为快照，对比政策台账的上一次快照。 */
final class ChangeDetector {
    private final ObjectMapper mapper;

    ChangeDetector(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 构造稳定排序的快照，字段变化（含仅废止日期变化）都会改变指纹。 */
    Map<String, Object> snapshot(CrawlModels.Guide g, List<CrawlModels.Attachment> atts) throws IOException {
        Map<String, Object> snapshot = new TreeMap<>();
        snapshot.put("abolitionDate", dateText(g.abolitionDate()));
        List<Map<String, Object>> attachmentList = new ArrayList<>();
        List<CrawlModels.Attachment> sorted = new ArrayList<>(atts == null ? List.of() : atts);
        sorted.sort(Comparator.comparing(CrawlModels.Attachment::attachmentId,
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(CrawlModels.Attachment::originalUrl, Comparator.nullsFirst(Comparator.naturalOrder())));
        for (var a : sorted) {
            Map<String, Object> item = new TreeMap<>();
            item.put("attachmentId", a.attachmentId());
            item.put("downloadStatus", a.downloadStatus());
            item.put("sha256", a.rawSha256());
            item.put("url", a.originalUrl());
            attachmentList.add(item);
        }
        snapshot.put("attachments", attachmentList);
        snapshot.put("categories", readList(g.categoriesJson()));
        snapshot.put("contentMd5", g.contentMd5());
        snapshot.put("documentNo", g.documentNo());
        snapshot.put("documentSpecies", g.documentSpecies());
        snapshot.put("implementationDate", dateText(g.implementationDate()));
        snapshot.put("issuingOrgans", readList(g.issuingOrgansJson()));
        snapshot.put("publishTime", dateText(g.publishTime()));
        snapshot.put("region", g.region());
        snapshot.put("source", g.source());
        snapshot.put("subject", g.subject());
        snapshot.put("title", g.title());
        snapshot.put("validityRaw", g.validityRaw());
        snapshot.put("validityStatus", g.validityStatus());
        snapshot.put("writtenTime", dateText(g.writtenTime()));
        return snapshot;
    }

    String snapshotJson(CrawlModels.Guide g, List<CrawlModels.Attachment> atts) throws IOException {
        return mapper.writeValueAsString(snapshot(g, atts));
    }

    boolean sameSnapshot(String prevJson, String newJson) {
        try {
            JsonNode prev = mapper.readTree(prevJson == null || prevJson.isBlank() ? "{}" : prevJson);
            JsonNode next = mapper.readTree(newJson);
            return prev != null && next != null && prev.equals(next);
        } catch (Exception e) {
            return false;
        }
    }

    /** 返回 {"changedFields":[...]}，供 changes.json 的 changed_fields 与人工排查使用。 */
    String diffFields(String prevJson, String newJson) {
        try {
            JsonNode prev = mapper.readTree(prevJson == null || prevJson.isBlank() ? "{}" : prevJson);
            JsonNode next = mapper.readTree(newJson);
            TreeSet<String> keys = new TreeSet<>();
            if (prev != null) prev.fieldNames().forEachRemaining(keys::add);
            if (next != null) next.fieldNames().forEachRemaining(keys::add);
            List<String> changed = new ArrayList<>();
            for (String key : keys) {
                JsonNode a = prev == null ? null : prev.get(key);
                JsonNode b = next == null ? null : next.get(key);
                if (a == null ? b != null : !a.equals(b)) changed.add(key);
            }
            return mapper.writeValueAsString(Map.of("changedFields", changed));
        } catch (Exception e) {
            return "{}";
        }
    }

    private List<String> readList(String json) throws IOException {
        if (json == null || json.isBlank()) return List.of();
        return mapper.readValue(json, new TypeReference<List<String>>() { });
    }

    private static String dateText(LocalDate date) {
        return date == null ? "" : date.toString();
    }
}
