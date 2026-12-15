package com.xinhuo.boaiagent.policy.ingestion;

import com.xinhuo.boaiagent.policy.document.AttachmentCorpusRepository;
import com.xinhuo.boaiagent.policy.document.CorpusFiles;
import com.xinhuo.boaiagent.policy.document.PolicyCorpusRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 应用内附件后台调度：扫描待处理附件入队，再让 Worker 领取执行。 */
public final class AttachmentWorkerScheduler {
    private static final Logger log = LoggerFactory.getLogger(AttachmentWorkerScheduler.class);

    private final IngestTaskRepository tasks;
    private final AttachmentCorpusRepository attachments;
    private final AttachmentParseWorker worker;
    private final PolicyCorpusRepository.Profile profile;
    private final int limit;
    private final int concurrency;
    private final boolean autoEnqueue;

    public AttachmentWorkerScheduler(IngestTaskRepository tasks, AttachmentCorpusRepository attachments,
                                     AttachmentParseWorker worker, PolicyCorpusRepository.Profile profile,
                                     int limit, int concurrency, boolean autoEnqueue) {
        if (profile == null) throw new IllegalArgumentException("后台附件 Worker 必须配置向量 profile");
        if (limit < 1 || limit > 10_000 || concurrency < 1 || concurrency > 8) {
            throw new IllegalArgumentException("附件后台任务数需为 1 至 10000，并发数需为 1 至 8");
        }
        this.tasks = tasks;
        this.attachments = attachments;
        this.worker = worker;
        this.profile = profile;
        this.limit = limit;
        this.concurrency = concurrency;
        this.autoEnqueue = autoEnqueue;
    }

    @Scheduled(fixedDelayString = "${policy.attachments.worker.interval-ms:30000}",
            initialDelayString = "${policy.attachments.worker.initial-delay-ms:10000}")
    public void tick() {
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            int enqueued = 0;
            if (autoEnqueue) {
                enqueued = enqueuePending();
            }
            var summary = worker.runAvailable(limit, concurrency);
            if (enqueued > 0 || summary.claimed() > 0) {
                log.info("附件后台调度：入队={} 领取={} 发布={} 仅解析={} 待外部解析={} 拒绝={} 未提交={}",
                        enqueued, summary.claimed(), summary.indexed(), summary.parsed(),
                        summary.needsExternalParse(), summary.rejected(), summary.notCommitted());
            }
        } catch (SQLException | IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("附件后台调度本轮失败：{}", e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            log.warn("附件后台调度本轮异常：{}", e.getClass().getSimpleName());
        }
    }

    /** 扫描可入队附件并提交持久任务；操作键包含附件、原件哈希与 profile，重复扫描幂等。 */
    public int enqueuePending() throws SQLException, IOException {
        int submitted = 0;
        for (var record : attachments.listForEnqueue(limit)) {
            String payload = CorpusFiles.JSON.writeValueAsString(new AttachmentTaskInput(
                    AttachmentTaskInput.RECIPE, record.id(), profile.id()));
            String operationKey = AttachmentTaskInput.operationKey(record.id(), record.rawSha256(), profile.id());
            tasks.submit(IngestTaskRepository.TASK_PARSE_ATTACHMENT, operationKey, payload, 3);
            submitted++;
        }
        return submitted;
    }
}
