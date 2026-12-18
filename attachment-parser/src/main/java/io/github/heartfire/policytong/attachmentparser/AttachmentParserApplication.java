package io.github.heartfire.policytong.attachmentparser;

import io.github.heartfire.policytong.policy.document.AttachmentCorpusRepository;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;
import io.github.heartfire.policytong.policy.ingestion.AttachmentParseWorker;
import io.github.heartfire.policytong.policy.ingestion.AttachmentTaskInput;
import io.github.heartfire.policytong.policy.ingestion.IngestTaskRepository;
import io.github.heartfire.policytong.policy.parsing.MineruClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 附件解析独立服务（Maven 独立工程，端口默认 8126）。
 * 仅做「领取 PARSE_ATTACHMENT 任务 → 解析附件 → 写入 version/chunk（PARSED）」，不调用 Embedding、不发布索引；
 * 向量化由主应用的 VECTOR 任务统一完成。任务队列与主应用共用 policy_ingestion.t_policy_ingest_task。
 */
@SpringBootApplication
@EnableScheduling
public class AttachmentParserApplication {
    private static final Logger log = LoggerFactory.getLogger(AttachmentParserApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(AttachmentParserApplication.class, args);
    }

    @Bean
    IngestTaskRepository attachmentIngestTaskRepository(DataSource dataSource) throws Exception {
        var repository = new IngestTaskRepository(dataSource::getConnection);
        repository.initializeSchema();
        return repository;
    }

    @Bean
    AttachmentCorpusRepository attachmentCorpusRepository(DataSource dataSource) {
        return new AttachmentCorpusRepository(dataSource::getConnection);
    }

    @Bean
    AttachmentParseWorker attachmentParseWorker(IngestTaskRepository tasks, AttachmentCorpusRepository repository,
                                                @Value("${policy.attachments.mineru.token:${MINERU_API_TOKEN:}}") String mineruToken,
                                                @Value("${policy.attachments.mineru.poll-interval-ms:5000}") long pollIntervalMs,
                                                @Value("${policy.attachments.mineru.poll-timeout-seconds:600}") long pollTimeoutSeconds) {
        AttachmentParseWorker.MineruSupport mineru = null;
        if (mineruToken != null && !mineruToken.isBlank()) {
            mineru = new AttachmentParseWorker.MineruSupport(new MineruClient(mineruToken),
                    Duration.ofMillis(Math.max(1, pollIntervalMs)),
                    Duration.ofSeconds(Math.max(1, pollTimeoutSeconds)));
        }
        // publisher 为 null：仅解析入库（PARSED），不做向量化/索引发布
        return new AttachmentParseWorker(tasks, repository, null, mineru);
    }

    @Bean
    AttachmentWorker attachmentWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments,
                                      AttachmentParseWorker worker,
                                      @Value("${policy.attachments.worker.limit:20}") int limit,
                                      @Value("${policy.attachments.worker.concurrency:2}") int concurrency,
                                      @Value("${policy.attachments.worker.auto-enqueue:true}") boolean autoEnqueue) {
        return new AttachmentWorker(tasks, attachments, worker, limit, concurrency, autoEnqueue);
    }

    /** 定时扫描待解析附件入队（parse-only 作用域），再领取任务解析。 */
    public static final class AttachmentWorker {
        private final IngestTaskRepository tasks;
        private final AttachmentCorpusRepository attachments;
        private final AttachmentParseWorker worker;
        private final int limit;
        private final int concurrency;
        private final boolean autoEnqueue;

        AttachmentWorker(IngestTaskRepository tasks, AttachmentCorpusRepository attachments,
                         AttachmentParseWorker worker, int limit, int concurrency, boolean autoEnqueue) {
            this.tasks = tasks;
            this.attachments = attachments;
            this.worker = worker;
            this.limit = limit;
            this.concurrency = concurrency;
            this.autoEnqueue = autoEnqueue;
        }

        @Scheduled(fixedDelayString = "${policy.attachments.worker.interval-ms:15000}",
                initialDelayString = "${policy.attachments.worker.initial-delay-ms:5000}")
        public void tick() {
            try {
                int enqueued = autoEnqueue ? enqueuePending() : 0;
                var summary = worker.runAvailable(limit, concurrency);
                if (enqueued > 0 || summary.claimed() > 0) {
                    log.info("附件解析服务：入队={} 领取={} 已解析={} 待外部解析={} 拒绝={} 未提交={}",
                            enqueued, summary.claimed(), summary.parsed(), summary.needsExternalParse(),
                            summary.rejected(), summary.notCommitted());
                }
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                log.warn("附件解析调度本轮失败：{} {}", e.getClass().getSimpleName(), e.getMessage());
            }
        }

        int enqueuePending() throws Exception {
            int submitted = 0;
            for (var record : attachments.listForEnqueue(limit)) {
                String profileScope = null; // parse-only
                String payload = CorpusFiles.JSON.writeValueAsString(
                        new AttachmentTaskInput(AttachmentTaskInput.RECIPE, record.id(), profileScope));
                String operationKey = AttachmentTaskInput.operationKey(record.id(), record.rawSha256(), profileScope);
                tasks.submit(IngestTaskRepository.TASK_PARSE_ATTACHMENT, operationKey, payload, 3);
                submitted++;
            }
            return submitted;
        }
    }
}
