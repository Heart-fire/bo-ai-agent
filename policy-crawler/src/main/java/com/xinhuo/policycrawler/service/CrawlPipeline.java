package com.xinhuo.policycrawler.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xinhuo.policycrawler.domain.CrawlModels;
import com.xinhuo.policycrawler.manifest.CaptureManifestV2;
import com.xinhuo.policycrawler.manifest.CrawlManifestWriter;
import com.xinhuo.policycrawler.site.bjpolicy.BeijingConfig;
import com.xinhuo.policycrawler.site.bjpolicy.BeijingPolicyAdapter;
import com.xinhuo.policycrawler.site.bjpolicy.BeijingPolicyModels;
import com.xinhuo.policycrawler.storage.CrawlKeys;
import com.xinhuo.policycrawler.storage.CrawlObjectStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 抓取编排：ROOT → INDEX → GUIDE → FINALIZE。
 * 状态与计数落在 policy_crawl；单条 GUIDE 失败只记录错误不终止整批；支持 stop 标记与 resume。
 */
@Service
public class CrawlPipeline {
    private static final Logger log = LoggerFactory.getLogger(CrawlPipeline.class);

    public record CrawlResult(Long runId, String status, int total, int success, int failed, int attachments,
                              String manifestKey, String message) { }

    private final CrawlRunService service;
    private final BeijingPolicyAdapter adapter;
    private final CrawlManifestWriter manifestWriter;
    private final CrawlObjectStore store;
    private final BeijingConfig config;
    private final ObjectMapper mapper;

    public CrawlPipeline(CrawlRunService service, BeijingPolicyAdapter adapter, CrawlManifestWriter manifestWriter,
                         CrawlObjectStore store, BeijingConfig config, ObjectMapper mapper) {
        this.service = service;
        this.adapter = adapter;
        this.manifestWriter = manifestWriter;
        this.store = store;
        this.config = config;
        this.mapper = mapper;
    }

    public CrawlResult run(CrawlRunService.StartRunRequest request) throws IOException {
        if (request.siteCode() == null || !BeijingPolicyAdapter.SITE_CODE.equals(request.siteCode())) {
            throw new IllegalArgumentException("当前仅支持站点：" + BeijingPolicyAdapter.SITE_CODE);
        }
        CrawlModels.Run run = service.start(request);
        log.info("【抓取开始】runId={} site={} batch={} limit={} trigger={}", run.id(), run.siteCode(), run.batchId(),
                run.targetLimit(), run.triggerType());
        return execute(run);
    }

    /** 对已创建的 run 执行编排（Web API 异步触发使用）。 */
    public CrawlResult executeRun(Long runId) throws IOException {
        CrawlModels.Run run = service.findRun(runId).orElseThrow(() -> new IllegalArgumentException("任务不存在：" + runId));
        log.info("【抓取开始】runId={} site={} batch={} limit={} trigger={}", run.id(), run.siteCode(), run.batchId(),
                run.targetLimit(), run.triggerType());
        return execute(run);
    }

    public CrawlResult resume(Long runId) throws IOException {
        var existing = service.findRun(runId).orElseThrow(() -> new IllegalArgumentException("任务不存在：" + runId));
        if ("SUCCESS".equals(existing.status()) && existing.stage() != null && existing.stage().equals("DONE")) {
            return result(existing, existing.reportJson(), null);
        }
        service.resetForResume(runId);
        log.info("【抓取续跑】runId={} 原阶段={} 原状态={}", runId, existing.stage(), existing.status());
        return execute(service.findRun(runId).orElseThrow());
    }

    private CrawlResult execute(CrawlModels.Run initial) throws IOException {
        long startedAt = System.currentTimeMillis();
        CrawlModels.Run run = initial;
        try {
            // ROOT：北京站点只有一个列表入口
            service.updateStage(run.id(), "ROOT", "RUNNING", null, null);
            log.info("【ROOT】runId={} 列表入口={}", run.id(), config.listUrl());
            List<CrawlModels.Root> roots = service.listRoots(run.id());
            CrawlModels.Root root;
            if (roots.isEmpty()) {
                root = service.addRoot(run.id(), config.listUrl(), BeijingPolicyAdapter.SITE_CODE, "北京市政策文件",
                        "SUCCESS", "{}");
            } else {
                root = roots.get(0);
            }
            if (checkStopped(run.id(), startedAt)) {
                return result(service.findRun(run.id()).orElseThrow(), null, null);
            }

            // INDEX：翻页取最新 N 条，item_md5 去重
            service.updateStage(run.id(), "INDEX", "RUNNING", null, null);
            log.info("【INDEX】runId={} 开始翻页抓取最新 {} 条", run.id(), run.targetLimit());
            List<BeijingPolicyModels.ListItem> latest;
            try {
                latest = adapter.fetchLatest(run.targetLimit());
            } catch (Exception e) {
                log.error("【INDEX失败】runId={} 错误={}", run.id(), message(e));
                service.addError(run.id(), BeijingPolicyAdapter.SITE_CODE, "INDEX", null, config.listUrl(),
                        "INDEX_FAILED", e.getClass().getSimpleName(), message(e), "{}");
                String report = buildReport(startedAt, run, null, "INDEX_FAILED");
                service.finish(run.id(), "FAILED", report, "INDEX_FAILED", message(e));
                return result(service.findRun(run.id()).orElseThrow(), report, message(e));
            }
            for (var item : latest) {
                service.addIndex(run.id(), root.id(), item.externalId(), item.itemId(), item.itemMd5(),
                        item.title(), item.url(), null, null);
            }
            service.markIgnoredDuplicates(run.id());
            List<CrawlModels.Index> indexes = service.listIndexes(run.id());
            int ignoredCount = (int) indexes.stream().filter(i -> "IGNORED".equals(i.status())).count();
            service.updateCounts(run.id(), 1, indexes.size(), 0, 0, 0, ignoredCount, 0);
            log.info("【INDEX完成】runId={} 列表条目={} 忽略重复={}", run.id(), indexes.size(), ignoredCount);
            if (checkStopped(run.id(), startedAt)) {
                return result(service.findRun(run.id()).orElseThrow(), null, null);
            }

            // GUIDE：逐条抓详情 + 附件上传 + 落库；单条失败记录错误后继续
            service.updateStage(run.id(), "GUIDE", "RUNNING", null, null);
            int success = 0, failed = 0, skipped = 0, attachments = 0;
            int processed = 0;
            log.info("【GUIDE】runId={} 待处理条目={}", run.id(), indexes.size());
            for (CrawlModels.Index index : indexes) {
                if (!"PENDING".equals(index.status())) {
                    if ("IGNORED".equals(index.status()) || "SKIPPED".equals(index.status())) skipped++;
                    continue;
                }
                if (checkStopped(run.id(), startedAt)) {
                    return result(service.findRun(run.id()).orElseThrow(), null, null);
                }
                processed++;
                log.info("【GUIDE】[{}/{}] item={} url={}", processed, indexes.size(), index.externalId(), index.url());
                try {
                    var crawled = adapter.crawlItem(toListItem(index), BeijingPolicyAdapter.SOURCE_ID, run.batchId());
                    CrawlModels.Guide savedGuide = persistGuide(run, index, crawled);
                    processAttachments(run, savedGuide, crawled, index);
                    String changeType = classifyChange(run, savedGuide);
                    attachments += crawled.attachments().size();
                    service.markIndexStatus(index.id(), "GUIDE_DONE", null);
                    success++;
                    log.info("【GUIDE完成】item={} title={} 附件={} 变更={} 成功={} 失败={}", index.externalId(),
                            index.title(), crawled.attachments().size(), changeType, success, failed);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    service.markIndexStatus(index.id(), "FAILED", "INTERRUPTED");
                    service.addError(run.id(), BeijingPolicyAdapter.SITE_CODE, "GUIDE", index.itemMd5(), index.url(),
                            "INTERRUPTED", "InterruptedException", "抓取被中断", "{}");
                    failed++;
                    updateProgress(run.id(), rootCount(indexes), success, failed, skipped, attachments);
                    return result(service.findRun(run.id()).orElseThrow(), null, "抓取被中断");
                } catch (Exception e) {
                    log.warn("【GUIDE失败】item={} url={} 错误={}", index.externalId(), index.url(), message(e));
                    service.markIndexStatus(index.id(), "FAILED", "GUIDE_FAILED");
                    service.addError(run.id(), BeijingPolicyAdapter.SITE_CODE, "GUIDE", index.itemMd5(), index.url(),
                            "GUIDE_FAILED", e.getClass().getSimpleName(), message(e), "{}");
                    failed++;
                }
                updateProgress(run.id(), rootCount(indexes), success, failed, skipped, attachments);
                service.updateStage(run.id(), "GUIDE", "RUNNING", null, null);
            }
            if (checkStopped(run.id(), startedAt)) {
                return result(service.findRun(run.id()).orElseThrow(), null, null);
            }

            // FINALIZE：从 crawl_guide 重建 Manifest v2 + batch.json
            service.updateStage(run.id(), "FINALIZE", "RUNNING", null, null);
            log.info("【FINALIZE】runId={} 成功={} 失败={} 附件={} 开始写 Manifest", run.id(), success, failed, attachments);
            List<CrawlModels.Guide> guides = service.listGuidesByRun(run.id());
            List<CaptureManifestV2.Entry> entries = new ArrayList<>();
            for (CrawlModels.Guide guide : guides) {
                entries.add(toManifestEntry(guide, run.batchId()));
            }
            String manifestKey = manifestWriter.writeManifest(BeijingPolicyAdapter.SOURCE_ID, run.batchId(), entries);
            String status = failed > 0 ? (success > 0 ? "PARTIAL" : "FAILED") : "SUCCESS";
            String summaryKey = manifestWriter.writeBatchSummary(new CaptureManifestV2.BatchSummary(
                    CaptureManifestV2.SCHEMA_VERSION, BeijingPolicyAdapter.SOURCE_ID, run.batchId(),
                    BeijingPolicyAdapter.SITE_CODE, run.targetLimit(), indexes.size(), success, failed, skipped,
                    attachments, status, run.createdAt() == null ? null : run.createdAt().toString(),
                    OffsetDateTime.now().toString(), manifestKey, null));
            CaptureManifestV2.ChangeSummary changeSummary = buildChangeSummary(guides, run, manifestKey);
            String changesKey = manifestWriter.writeChangeSummary(changeSummary);
            log.info("【变更清单】runId={} new={} changed={} unchanged={} key={}", run.id(),
                    changeSummary.new_count(), changeSummary.changed_count(), changeSummary.unchanged_count(), changesKey);
            String report = buildReport(startedAt, run, manifestKey, null);
            service.finish(run.id(), status, report, null, null);
            log.info("【抓取结束】runId={} status={} success={} failed={} manifest={}", run.id(), status, success, failed, manifestKey);
            return result(service.findRun(run.id()).orElseThrow(), report, null);
        } catch (IOException e) {
            log.error("【抓取异常】runId={} 阶段IO异常={}", run.id(), message(e));
            String report = buildReport(startedAt, run, null, "IO_ERROR");
            service.finish(run.id(), "FAILED", report, "IO_ERROR", message(e));
            return result(service.findRun(run.id()).orElseThrow(), report, message(e));
        } catch (RuntimeException e) {
            log.error("【抓取异常】runId={} 阶段运行异常={}", run.id(), message(e));
            String report = buildReport(startedAt, run, null, "PIPELINE_ERROR");
            service.finish(run.id(), "FAILED", report, "PIPELINE_ERROR", message(e));
            return result(service.findRun(run.id()).orElseThrow(), report, message(e));
        }
    }

    private CaptureManifestV2.ChangeSummary buildChangeSummary(List<CrawlModels.Guide> guides, CrawlModels.Run run,
                                                               String manifestKey) {
        int newCount = 0, changedCount = 0, unchangedCount = 0;
        List<CaptureManifestV2.ChangedItem> items = new ArrayList<>();
        for (CrawlModels.Guide guide : guides) {
            String type = guide.changeType() == null ? "UNCHANGED" : guide.changeType();
            switch (type) {
                case "NEW" -> newCount++;
                case "CHANGED" -> changedCount++;
                default -> unchangedCount++;
            }
            if (!"UNCHANGED".equals(type)) {
                items.add(new CaptureManifestV2.ChangedItem(guide.externalId(), guide.url(), guide.title(),
                        guide.documentNo(), dateText(guide.publishTime()), type, guide.contentMd5(),
                        changedFields(guide.changeDetailJson())));
            }
        }
        return new CaptureManifestV2.ChangeSummary(CaptureManifestV2.CHANGE_SCHEMA_VERSION,
                BeijingPolicyAdapter.SOURCE_ID, run.batchId(), BeijingPolicyAdapter.SITE_CODE, manifestKey,
                OffsetDateTime.now().toString(), newCount, changedCount, unchangedCount, List.copyOf(items));
    }

    private List<String> changedFields(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) return List.of();
        try {
            var node = mapper.readTree(detailJson).path("changedFields");
            if (!node.isArray()) return List.of();
            List<String> fields = new ArrayList<>();
            for (var field : node) if (field.isTextual() && !field.asText().isBlank()) fields.add(field.asText());
            return List.copyOf(fields);
        } catch (IOException e) {
            return List.of();
        }
    }

    private CrawlModels.Guide persistGuide(CrawlModels.Run run, CrawlModels.Index index,
                                           BeijingPolicyAdapter.CrawledItem crawled) throws IOException {
        var existing = service.findGuideByRunAndItemMd5(run.id(), index.itemMd5());
        if (existing.isPresent()) return existing.orElseThrow();
        var entry = crawled.entry();
        OffsetDateTime now = OffsetDateTime.now();
        var guide = new CrawlModels.Guide(null, run.id(), BeijingPolicyAdapter.SITE_CODE,
                BeijingPolicyAdapter.SOURCE_ID, index.itemId(), index.itemMd5(), index.externalId(),
                entry.url(), entry.final_url(), entry.title(), entry.document_no(),
                mapper.writeValueAsString(entry.issuing_organs() == null ? List.of() : entry.issuing_organs()),
                entry.category(), parseDate(entry.written_time()), parseDate(entry.publish_time()),
                parseDate(entry.implementation_date()), parseDate(entry.abolition_date()), entry.validity_raw(),
                entry.validity_status() == null ? "UNKNOWN" : entry.validity_status(), entry.region(),
                mapper.writeValueAsString(entry.category() == null ? List.of() : List.of(entry.category())),
                entry.source(), entry.document_species(), entry.content_md5(),
                entry.raw_page() == null ? null : entry.raw_page().raw_path(),
                entry.raw_page() == null ? null : entry.raw_page().raw_sha256(),
                entry.normalized_html() == null ? null : entry.normalized_html().path(),
                entry.normalized_html() == null ? null : entry.normalized_html().sha256(),
                entry.markdown() == null ? null : entry.markdown().path(),
                entry.markdown() == null ? null : entry.markdown().sha256(),
                mapper.writeValueAsString(entry.links() == null ? List.of() : entry.links()),
                "CAPTURED", null, null, "{}", now, now);
        return service.addGuide(guide);
    }

    /** 变更判定：以元数据 + 正文 content_md5 + 附件指纹作为快照，对比政策台账的上一次快照。 */
    private String classifyChange(CrawlModels.Run run, CrawlModels.Guide guide) throws IOException {
        var fresh = service.findGuide(guide.id()).orElseThrow();
        if (fresh.changeType() != null) return fresh.changeType();
        List<CrawlModels.Attachment> atts = service.listAttachments(fresh.id());
        Map<String, Object> snapshot = buildSnapshot(fresh, atts);
        String snapshotJson = mapper.writeValueAsString(snapshot);
        String fingerprint = CrawlKeys.sha256(snapshotJson.getBytes(StandardCharsets.UTF_8));
        String policyKey = fresh.externalId() == null || fresh.externalId().isBlank()
                ? fresh.url() : fresh.externalId();
        String changeType = service.classifyPolicyChange(fresh.id(), run.id(), fresh.siteCode(), policyKey,
                fresh.title(), fresh.documentNo(), fresh.publishTime(), fresh.validityStatus(), fresh.contentMd5(),
                fingerprint, snapshotJson);
        log.info("【变更判定】runId={} item={} changeType={}", run.id(), policyKey, changeType);
        return changeType;
    }

    private Map<String, Object> buildSnapshot(CrawlModels.Guide g, List<CrawlModels.Attachment> atts)
            throws IOException {
        Map<String, Object> snapshot = new TreeMap<>();
        snapshot.put("abolitionDate", dateText(g.abolitionDate()));
        List<Map<String, Object>> attachmentList = new ArrayList<>();
        List<CrawlModels.Attachment> sorted = new ArrayList<>(atts);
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

    private void processAttachments(CrawlModels.Run run, CrawlModels.Guide guide,
                                    BeijingPolicyAdapter.CrawledItem crawled, CrawlModels.Index index) {
        if (!service.listAttachments(guide.id()).isEmpty()) return;
        for (var processed : crawled.attachments()) {
            var candidate = processed.candidate();
            var saved = service.addAttachment(run.id(), guide.id(), BeijingPolicyAdapter.SITE_CODE,
                    candidate.attachmentId(), processed.placeholder(), candidate.anchorText(), candidate.url(),
                    candidate.finalUrl(), candidate.relationHint());
            if ("success".equals(processed.status())) {
                service.markAttachmentSuccess(saved.id(), processed.rawKey(), processed.rawSha256(),
                        processed.rawBytes() == null ? 0 : processed.rawBytes(), processed.contentType(),
                        processed.downloadedAt());
            } else {
                service.markAttachmentFailed(saved.id(), 3, processed.errorMessage());
                service.addError(run.id(), BeijingPolicyAdapter.SITE_CODE, "ATTACHMENT", index.itemMd5(),
                        candidate.url(), "ATTACHMENT_FAILED", "DownloadError",
                        processed.errorMessage() == null ? "附件下载失败" : processed.errorMessage(),
                        "{\"attachmentId\":\"" + candidate.attachmentId() + "\"}");
            }
        }
    }

    private CaptureManifestV2.Entry toManifestEntry(CrawlModels.Guide g, String batchId) throws IOException {
        List<String> organs = readList(g.issuingOrgansJson());
        List<CaptureManifestV2.Link> links = readLinks(g.attachmentInfoJson());
        long rawBytes = 0;
        if (g.rawPageKey() != null && !g.rawPageKey().isBlank() && store.exists(g.rawPageKey())) {
            rawBytes = store.size(g.rawPageKey());
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("guideId", g.id().toString());
        return new CaptureManifestV2.Entry(CaptureManifestV2.SCHEMA_VERSION, g.sourceId(), batchId, g.externalId(),
                g.url(), g.finalUrl(), g.createdAt() == null ? null : g.createdAt().toString(), 200,
                "text/html; charset=utf-8", g.title(), g.documentNo(), organs, g.subject(), g.source(),
                dateText(g.writtenTime()), dateText(g.publishTime()), dateText(g.implementationDate()),
                dateText(g.abolitionDate()), g.validityRaw(), g.validityStatus(), g.region(), g.documentSpecies(),
                g.contentMd5(), new CaptureManifestV2.RawPage(g.rawPageKey(), g.rawPageSha256(), rawBytes),
                new CaptureManifestV2.StoredRef(g.normalizedHtmlKey(), g.normalizedHtmlSha256()),
                new CaptureManifestV2.StoredRef(g.markdownKey(), g.markdownSha256()), links, extra);
    }

    private List<String> readList(String json) throws IOException {
        if (json == null || json.isBlank()) return List.of();
        return mapper.readValue(json, new TypeReference<List<String>>() { });
    }

    private List<CaptureManifestV2.Link> readLinks(String json) throws IOException {
        if (json == null || json.isBlank()) return List.of();
        return mapper.readValue(json, new TypeReference<List<CaptureManifestV2.Link>>() { });
    }

    private static BeijingPolicyModels.ListItem toListItem(CrawlModels.Index index) {
        return new BeijingPolicyModels.ListItem(index.title(), index.url(), index.externalId(), index.itemId(),
                index.itemMd5(), List.of());
    }

    private boolean checkStopped(Long runId, long startedAt) throws IOException {
        var run = service.findRun(runId).orElseThrow();
        if (!run.stopRequested()) return false;
        String status = "STOPPED";
        String report = buildReport(startedAt, run, null, "STOP_REQUESTED");
        service.finish(runId, status, report, "STOP_REQUESTED", "收到停止请求");
        return true;
    }

    private void updateProgress(Long runId, int rootCount, int success, int failed, int skipped, int attachments) {
        var run = service.findRun(runId).orElseThrow();
        int guides = service.countGuides(BeijingPolicyAdapter.SITE_CODE, runId, null, null);
        service.updateCounts(runId, rootCount, run.indexCount(), guides, success, failed, skipped, attachments);
    }

    private static int rootCount(List<CrawlModels.Index> indexes) {
        return 1;
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.strip());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String dateText(LocalDate date) {
        return date == null ? "" : date.toString();
    }

    /** 报告以数据库当前状态为准统计 root/index/guide/attachment 分组计数，续跑后也准确。 */
    private String buildReport(long startedAt, CrawlModels.Run run, String manifestKey, String errorCode) {
        Map<String, Integer> indexCounts = new LinkedHashMap<>();
        for (var sc : service.countIndexStatuses(run.id())) {
            indexCounts.put(sc.status(), (int) sc.count());
        }
        int indexTotalFromDb = indexCounts.values().stream().mapToInt(Integer::intValue).sum();
        int indexTotal = indexTotalFromDb > 0 ? indexTotalFromDb : run.indexCount();
        int indexFailed = indexCounts.getOrDefault("FAILED", 0);
        int indexIgnored = indexCounts.getOrDefault("IGNORED", 0) + indexCounts.getOrDefault("SKIPPED", 0);
        int indexProcessed = indexCounts.getOrDefault("GUIDE_DONE", 0);

        Map<String, Integer> changeCounts = new LinkedHashMap<>();
        for (var cc : service.countGuideChanges(run.id())) {
            changeCounts.put(cc.changeType(), (int) cc.count());
        }
        int guideTotal = service.countGuidesByRun(run.id());
        var attStats = service.attachmentStats(run.id());

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("durationMs", System.currentTimeMillis() - startedAt);
        report.put("rootCount", service.listRoots(run.id()).size());
        report.put("success", indexProcessed);
        report.put("failed", indexFailed);
        report.put("skipped", indexIgnored);
        report.put("guides", guideTotal);
        report.put("attachments", attStats.total());
        report.put("indexTotal", indexTotal);
        report.put("indexFailed", indexFailed);
        report.put("indexIgnored", indexIgnored);
        report.put("indexProcessed", indexProcessed);
        report.put("guideTotal", guideTotal);
        report.put("guideSuccess", indexProcessed);
        report.put("guideFailed", indexFailed);
        report.put("newCount", changeCounts.getOrDefault("NEW", 0));
        report.put("changedCount", changeCounts.getOrDefault("CHANGED", 0));
        report.put("unchangedCount", changeCounts.getOrDefault("UNCHANGED", 0));
        report.put("attachmentTotal", attStats.total());
        report.put("uniqueAttachments", attStats.distinctCount());
        report.put("attachmentSuccess", attStats.success());
        report.put("attachmentFailed", attStats.failed());
        service.findPreviousValidRun(run.siteCode(), run.id())
                .ifPresent(prev -> report.put("compareRunId", prev.id()));
        if (manifestKey != null) report.put("manifestKey", manifestKey);
        if (errorCode != null) report.put("errorCode", errorCode);
        try {
            return mapper.writeValueAsString(report);
        } catch (IOException e) {
            return "{}";
        }
    }

    private CrawlResult result(CrawlModels.Run run, String reportJson, String message) {
        String manifestKey = null;
        if (reportJson != null) {
            try {
                manifestKey = mapper.readTree(reportJson).path("manifestKey").asText(null);
            } catch (Exception ignored) { }
        }
        return new CrawlResult(run.id(), run.status(), run.indexCount(), run.successCount(), run.failedCount(),
                run.attachmentCount(), manifestKey, message == null ? run.errorMessage() : message);
    }

    private static String message(Throwable e) {
        String m = e.getMessage();
        String text = e.getClass().getSimpleName() + (m == null ? "" : ": " + m);
        return text.length() > 500 ? text.substring(0, 500) : text;
    }
}
