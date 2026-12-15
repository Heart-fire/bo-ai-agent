package com.xinhuo.boaiagent.policy.document;

import com.xinhuo.boaiagent.policy.ingestion.AttachmentParseWorker;
import com.xinhuo.boaiagent.policy.ingestion.AttachmentWorkerScheduler;
import com.xinhuo.boaiagent.policy.ingestion.IngestTaskRepository;
import com.xinhuo.boaiagent.policy.parsing.MineruClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** 可选的 Spring 常驻附件 Worker：默认关闭，启用后定时扫描待处理附件并解析发布。 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "policy.attachments.worker", name = "enabled", havingValue = "true")
public class AttachmentWorkerConfiguration {
    @Bean
    AttachmentCorpusRepository attachmentCorpusRepository(DataSource dataSource) {
        return new AttachmentCorpusRepository(dataSource::getConnection);
    }

    @Bean
    IngestTaskRepository attachmentIngestTaskRepository(DataSource dataSource) {
        return new IngestTaskRepository(dataSource::getConnection);
    }

    @Bean
    AttachmentParseWorker attachmentParseWorker(
            IngestTaskRepository attachmentIngestTaskRepository,
            AttachmentCorpusRepository attachmentCorpusRepository,
            PolicyCorpusRepository.Profile policyEmbeddingProfile,
            @Qualifier("dashscopeEmbeddingModel") EmbeddingModel embeddingModel,
            @Value("${MINERU_API_TOKEN:}") String mineruToken,
            @Value("${policy.attachments.mineru.poll-interval-ms:5000}") long mineruPollIntervalMs,
            @Value("${policy.attachments.mineru.poll-timeout-seconds:600}") long mineruPollTimeoutSeconds) {
        var publisher = new AttachmentParseWorker.Publisher(policyEmbeddingProfile, texts -> {
            List<float[]> vectors = new ArrayList<>();
            for (int start = 0; start < texts.size(); start += 8) {
                vectors.addAll(embeddingModel.embed(texts.subList(start, Math.min(start + 8, texts.size()))));
            }
            return vectors;
        });
        AttachmentParseWorker.MineruSupport mineru = null;
        if (mineruToken != null && !mineruToken.isBlank()) {
            mineru = new AttachmentParseWorker.MineruSupport(new MineruClient(mineruToken),
                    Duration.ofMillis(Math.max(1, mineruPollIntervalMs)),
                    Duration.ofSeconds(Math.max(1, mineruPollTimeoutSeconds)));
        }
        return new AttachmentParseWorker(attachmentIngestTaskRepository, attachmentCorpusRepository, publisher, mineru);
    }

    @Bean
    AttachmentWorkerScheduler attachmentWorkerScheduler(
            IngestTaskRepository attachmentIngestTaskRepository,
            AttachmentCorpusRepository attachmentCorpusRepository,
            AttachmentParseWorker attachmentParseWorker,
            PolicyCorpusRepository.Profile policyEmbeddingProfile,
            @Value("${policy.attachments.worker.limit:20}") int limit,
            @Value("${policy.attachments.worker.concurrency:2}") int concurrency,
            @Value("${policy.attachments.worker.auto-enqueue:true}") boolean autoEnqueue) {
        return new AttachmentWorkerScheduler(attachmentIngestTaskRepository, attachmentCorpusRepository,
                attachmentParseWorker, policyEmbeddingProfile, limit, concurrency, autoEnqueue);
    }
}
