package io.github.heartfire.policytong.policy.ingestion;

import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按批次 changes.json 执行增量更新：只导入 NEW/CHANGED 条目，再逐条回查发布是否真正落地。
 * CLI apply-update 与后台向量更新共用同一链路，避免“接口返回成功”和“政策已可检索”各说各话。
 */
public final class PolicyUpdateService {
    private final PolicyCorpusRepository repository;

    public PolicyUpdateService(PolicyCorpusRepository repository) {
        this.repository = repository;
    }

    public record Publisher(PolicyCorpusRepository.Profile profile, HtmlCorpusImporter.Encoder encoder) {
        public Publisher {
            if (profile == null || encoder == null) {
                throw new IllegalArgumentException("更新发布需要同时提供 profile 与 encoder");
            }
        }
    }

    /**
     * @param changesKey          对象存储中的 changes.json 键
     * @param expectedManifestKey 非空时校验 changes.json 指向的清单与触发批次一致
     */
    public Map<String, Object> apply(ObjectStore store, String changesKey, String expectedManifestKey,
                                     Publisher publisher) throws Exception {
        if (changesKey == null || changesKey.isBlank() || changesKey.contains("..")) {
            throw new IllegalArgumentException("changesKey 无效");
        }
        PolicyUpdatePlan plan = PolicyUpdatePlan.parse(store.get(changesKey));
        if (expectedManifestKey != null && !expectedManifestKey.isBlank()
                && !expectedManifestKey.equals(plan.manifestKey())) {
            throw new IllegalArgumentException("changes.json 指向的采集清单与当前批次不一致");
        }
        var targets = plan.targetExternalIds();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("changesKey", changesKey);
        result.put("sourceId", plan.sourceId());
        result.put("batchId", plan.batchId());
        result.put("manifestKey", plan.manifestKey());
        result.put("newCount", plan.newCount());
        result.put("changedCount", plan.changedCount());
        result.put("unchangedCount", plan.unchangedCount());
        result.put("targetExternalIds", targets);
        List<Map<String, Object>> itemViews = new ArrayList<>();
        for (var item : plan.items()) {
            if (!"NEW".equals(item.changeType()) && !"CHANGED".equals(item.changeType())) continue;
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("external_id", item.externalId());
            view.put("url", item.url());
            view.put("title", item.title());
            view.put("document_no", item.documentNo());
            view.put("change_type", item.changeType());
            view.put("content_md5", item.contentMd5());
            view.put("changed_fields", item.changedFields());
            itemViews.add(view);
        }
        result.put("items", itemViews);
        if (targets.isEmpty()) {
            result.put("skipped", true);
            result.put("message", "本批无 NEW/CHANGED 条目，无需导入");
            result.put("imported", 0);
            result.put("failed", 0);
            result.put("states", Map.of());
            result.put("outcomes", List.of());
            result.put("publication", List.of());
            result.put("publicationSummary", Map.of("targets", 0, "published", 0,
                    "notIndexed", 0, "metadataMismatch", 0, "verified", true));
            result.put("verified", true);
            result.put("status", "VERIFIED");
            return result;
        }
        var importer = new CaptureManifestV2Importer(repository);
        List<HtmlCorpusImporter.Outcome> outcomes = importer.importManifest(
                store, plan.manifestKey(), publisher.profile(), publisher.encoder(), targets);
        Map<String, Integer> states = new LinkedHashMap<>();
        int imported = 0;
        for (var outcome : outcomes) {
            states.merge(outcome.state(), 1, Integer::sum);
            if ("INDEXED".equals(outcome.state()) || "PARSED".equals(outcome.state())) imported++;
        }
        int failed = outcomes.size() - imported;
        result.put("imported", imported);
        result.put("failed", failed);
        result.put("states", states);
        result.put("outcomes", outcomes);
        List<Map<String, Object>> publication = new ArrayList<>();
        int published = 0;
        int metadataMismatch = 0;
        for (var item : plan.items()) {
            if (!"NEW".equals(item.changeType()) && !"CHANGED".equals(item.changeType())) continue;
            Map<String, Object> check = new LinkedHashMap<>(
                    repository.verifyUpdatePublication(plan.sourceId(), plan.batchId(), item.externalId()));
            check.put("changeType", item.changeType());
            check.put("title", item.title());
            check.put("reason", publicationReason(check));
            publication.add(check);
            if ("PUBLISHED".equals(check.get("reason"))) published++;
            else if ("METADATA_MISMATCH".equals(check.get("reason"))) metadataMismatch++;
        }
        int notIndexed = publication.size() - published - metadataMismatch;
        boolean verified = failed == 0 && publication.size() == published;
        result.put("publication", publication);
        result.put("publicationSummary", Map.of(
                "targets", publication.size(), "published", published,
                "notIndexed", notIndexed,
                "metadataMismatch", metadataMismatch,
                "verified", verified));
        result.put("verified", verified);
        result.put("status", verified ? "VERIFIED" : "FAILED");
        if (verified) {
            result.put("message", "目标政策全部索引且元数据一致");
        } else {
            List<String> reasons = new ArrayList<>();
            if (failed > 0) reasons.add("导入失败 " + failed + " 条");
            if (notIndexed > 0) reasons.add("未索引 " + notIndexed + " 条");
            if (metadataMismatch > 0) reasons.add("元数据不一致 " + metadataMismatch + " 条");
            if (reasons.isEmpty()) reasons.add("发布核验未通过");
            result.put("message", "发布核验未通过：" + String.join("、", reasons));
        }
        return result;
    }

    /** 单条目标政策的未发布原因，供后台直接展示。 */
    static String publicationReason(Map<String, Object> check) {
        if (!Boolean.TRUE.equals(check.get("found"))) return "DOCUMENT_NOT_FOUND";
        if (!Boolean.TRUE.equals(check.get("indexed"))) return "NOT_INDEXED";
        if (!Boolean.TRUE.equals(check.get("metadataMatches"))) return "METADATA_MISMATCH";
        return "PUBLISHED";
    }
}
