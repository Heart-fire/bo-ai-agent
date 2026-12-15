package com.xinhuo.boaiagent.policy.document;

import com.xinhuo.boaiagent.app.PolicyApp;
import com.xinhuo.boaiagent.policy.ingestion.HtmlCorpusImporter;
import com.xinhuo.boaiagent.policy.ingestion.IngestTaskRepository;
import com.xinhuo.boaiagent.policy.ingestion.OfficialCorpusFetcher;
import com.xinhuo.boaiagent.policy.retrieval.CorpusVectorStore;
import com.xinhuo.boaiagent.policy.retrieval.PolicyEvidenceService;
import com.xinhuo.boaiagent.rag.QueryRewriter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 真实PG配合合成政策和三维测试向量，不测语义效果。 */
@EnabledIfEnvironmentVariable(named = "POLICY_INGEST_TEST_DB", matches = "true")
class PolicyCorpusIntegrationTest {
    private static IngestTaskRepository.Connections connections;
    private static PolicyCorpusRepository repository;
    private static final PolicyCorpusRepository.Profile PROFILE = new PolicyCorpusRepository.Profile(
            "synthetic-3d-v1", "test", "fixed-vector", "test-v1", 3, "title-text-v1");
    private static final String URL = "https://rsj.beijing.gov.cn/__synthetic__/guide.html";
    @TempDir Path root;

    @BeforeAll static void initialize() throws Exception {
        String port = System.getenv().getOrDefault("POLICY_INGEST_DB_PORT", "55432");
        if (!port.matches("[0-9]{1,5}")) throw new IllegalArgumentException("本机测试端口无效");
        connections = () -> DriverManager.getConnection("jdbc:postgresql://127.0.0.1:" + port + "/policy_agent_local_test",
                "policy_dev", System.getenv().getOrDefault("POLICY_INGEST_DB_PASSWORD", "policy_local_dev"));
        repository = new PolicyCorpusRepository(connections);
        repository.initializeSchema();
    }

    @BeforeEach void clearDedicatedSchemaData() throws Exception {
        try (var connection = connections.open(); var statement = connection.createStatement()) {
            statement.execute("TRUNCATE policy_corpus.t_policy_attachment,policy_corpus.t_document_index,policy_corpus.t_policy_embedding,policy_corpus.t_policy_chunk,"
                    + "policy_corpus.t_source_capture,policy_corpus.t_policy_version,policy_corpus.t_policy_document,policy_corpus.t_embedding_profile");
        }
    }

    private Path manifest(String batch, String date, String body) throws Exception {
        Files.createDirectories(root);
        byte[] raw = ("<meta charset='utf-8'><title>合成办事指南</title><article><p>" + body + "</p></article>").getBytes(StandardCharsets.UTF_8);
        String key = CorpusFiles.saveRaw(root, raw, true);
        var entry = CorpusFiles.JSON.createObjectNode().put("schema_version", "1.0").put("source_id", "synthetic-source")
                .put("batch_id", batch).put("external_id", "guide-one").put("url", URL).put("content_type", "text/html")
                .put("fetched_at", date).put("http_status", 200).put("raw_path", key).put("raw_sha256", CorpusFiles.hash(raw))
                .put("raw_bytes", raw.length).put("content_selector", "article");
        Path path = root.resolve(batch + ".jsonl");
        Files.writeString(path, entry.toString() + "\n");
        return path;
    }

    private void index(Path manifest) throws Exception {
        new HtmlCorpusImporter(repository).importManifest(root, manifest, PROFILE,
                text -> text.stream().map(t -> new float[]{1, 0, 0}).toList());
    }

    private List<Document> query() throws Exception { return repository.search(PROFILE, new float[]{1, 0, 0}, 5, 0.6); }
    private long count(String table) throws Exception {
        try (var connection = connections.open(); var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT count(*) FROM policy_corpus." + table)) {
            result.next(); return result.getLong(1);
        }
    }

    @Test void repeatedImportsAndNewObservationsDoNotDuplicateDocumentsVersionsOrVectors() throws Exception {
        String body = "这是一份合成测试指南，不是真实政策。申请人需准备示例材料甲并核对正式来源。";
        Path first = manifest("first", "2026-11-28T10:00:00+08:00", body);
        index(first); index(first);
        index(manifest("again", "2026-11-29T10:00:00+08:00", body));
        assertEquals(1, count("t_policy_document")); assertEquals(1, count("t_policy_version"));
        assertEquals(2, count("t_source_capture")); assertEquals(1, count("t_policy_embedding"));
        assertEquals(1, query().size());
        assertTrue(query().getFirst().getMetadata().containsKey("raw_sha256"));
        repository.initializeSchema();
    }

    @Test void changedContentPublishesNewVersionAndLateOldBatchCannotReplaceIt() throws Exception {
        index(manifest("new", "2026-11-29T10:00:00+08:00", "合成新版指南，不是真实政策。新增示例材料乙，材料要求应以正式办事指南为准。"));
        index(manifest("old", "2026-11-28T10:00:00+08:00", "合成旧版指南，不是真实政策。只要求示例材料甲，测试旧批次晚到时的发布保护。"));
        assertEquals(2, count("t_policy_version"));
        assertTrue(query().getFirst().getText().contains("材料乙"));
        assertEquals(1, count("t_document_index"));
    }

    @Test void modelFailureDoesNotPublishPartialDataOrHidePreviousVersion() throws Exception {
        index(manifest("old", "2026-11-28T10:00:00+08:00", "合成旧指南，不是真实政策。原有示例材料甲用于验证已发布索引不会被失败任务覆盖。"));
        Path next = manifest("next", "2026-11-29T10:00:00+08:00", "合成新指南，不是真实政策。新材料乙只用于测试模型故障与已发布数据的隔离。" );
        assertThrows(IllegalStateException.class, () -> new HtmlCorpusImporter(repository).importManifest(root, next, PROFILE,
                text -> { throw new IllegalStateException("合成模型故障"); }));
        assertEquals(2, count("t_policy_version"));
        assertTrue(query().getFirst().getText().contains("材料甲"));
    }

    @Test void wrongDimensionsAndChangedProfileAreRejectedWithoutPublishing() throws Exception {
        Path manifest = manifest("dimension", "2026-11-29T10:00:00+08:00", "合成测试资料，不是真实政策。用于验证模型维度变化不能进入旧向量空间并参与检索。" );
        assertThrows(IllegalArgumentException.class, () -> new HtmlCorpusImporter(repository).importManifest(root, manifest, PROFILE,
                text -> text.stream().map(t -> new float[]{1, 0}).toList()));
        assertEquals(1, count("t_policy_version"));
        assertEquals(0, count("t_document_index"));
        repository.ensureProfile(PROFILE);
        assertThrows(IllegalArgumentException.class, () -> repository.ensureProfile(new PolicyCorpusRepository.Profile(
                PROFILE.id(), "test", "another-model", "test-v1", 3, "title-text-v1")));
        assertThrows(IllegalArgumentException.class, () -> PolicyCorpusRepository.vectorLiteral(new float[]{0, 0, 0}, 3));
        assertThrows(IllegalArgumentException.class, () -> PolicyCorpusRepository.vectorLiteral(new float[]{1, Float.NaN, 0}, 3));
    }

    @Test void changedCaptureInputCannotSilentlyRewriteEvidence() throws Exception {
        Path manifest = manifest("same", "2026-11-29T10:00:00+08:00", "合成测试资料，不是真实政策。此处用于验证原始抓取记录不可被同键不同内容静默修改。" );
        index(manifest);
        var entry = CorpusFiles.JSON.readTree(Files.readString(manifest));
        ((com.fasterxml.jackson.databind.node.ObjectNode) entry).put("issuer_raw", "改写后的机关");
        Files.writeString(manifest, entry.toString() + "\n");
        assertThrows(IllegalArgumentException.class, () -> index(manifest));
        assertEquals(1, count("t_source_capture"));
    }

    @Test void pdfAndFetchFailuresAreRegisteredButNeverClaimedAsIndexed() throws Exception {
        var plan = new OfficialCorpusFetcher.Plan("synthetic-source", "mixed", List.of("rsj.beijing.gov.cn"),
                List.of(new OfficialCorpusFetcher.Target(URL, null, null),
                        new OfficialCorpusFetcher.Target("https://rsj.beijing.gov.cn/__synthetic__/missing", null, null)));
        Path manifest = new OfficialCorpusFetcher((uri, limit) -> uri.getPath().endsWith("missing")
                ? new OfficialCorpusFetcher.Response(404, "text/plain", null, "缺失".getBytes(StandardCharsets.UTF_8))
                : new OfficialCorpusFetcher.Response(200, "application/pdf", null, "%PDF-合成待解析文件".getBytes(StandardCharsets.UTF_8)), 0).fetch(plan, root);
        var result = new HtmlCorpusImporter(repository).importManifest(root, manifest, null, null);
        assertEquals(List.of("DEFERRED", "FETCH_FAILED"), result.stream().map(HtmlCorpusImporter.Outcome::state).toList());
        assertEquals(2, count("t_source_capture")); assertEquals(0, count("t_document_index"));
    }

    @Test void parseOnlyImportCanLaterBeIndexedAndReadByANewRepositoryInstance() throws Exception {
        Path manifest = manifest("parse", "2026-11-29T10:00:00+08:00", "合成测试指南，不是真实政策。先不调用模型保存正文，再使用同一清单完成向量化和发布。" );
        new HtmlCorpusImporter(repository).importManifest(root, manifest, null, null);
        assertEquals(1, count("t_policy_version")); assertEquals(0, count("t_document_index"));
        index(manifest);
        var restarted = new PolicyCorpusRepository(connections);
        assertEquals(1, restarted.search(PROFILE, new float[]{1, 0, 0}, 5, 0.6).size());
    }

    @Test void imageOnlyInterpretationIsDeferredWithoutCallingEmbedding() throws Exception {
        var plan = new OfficialCorpusFetcher.Plan("synthetic-source", "image-only", List.of("rsj.beijing.gov.cn"),
                List.of(new OfficialCorpusFetcher.Target(URL, null, "article")));
        Path manifest = new OfficialCorpusFetcher((uri, limit) -> uri.getPath().endsWith("picture.webp")
                ? new OfficialCorpusFetcher.Response(200, "image/webp", null, "合成图片".getBytes(StandardCharsets.UTF_8))
                : new OfficialCorpusFetcher.Response(200, "text/html", null,
                "<article><img src='picture.webp'></article>".getBytes(StandardCharsets.UTF_8)), 0).fetch(plan, root);
        var result = new HtmlCorpusImporter(repository).importManifest(root, manifest, PROFILE,
                text -> { fail("纯图片不应调用Embedding"); return List.of(); });
        assertEquals("DEFERRED", result.getFirst().state());
        assertEquals(1, count("t_source_capture"));
        assertEquals(0, count("t_policy_version"));
        assertEquals(0, count("t_document_index"));
    }

    @Test void persistentRetrievalFeedsTheRealQuestionAnswerChainWithSourceEvents() throws Exception {
        index(manifest("answer", "2026-11-29T10:00:00+08:00", "合成测试指南，不是真实政策。示例申请材料为甲表，此内容只用于验证证据传递链路。"));
        var store = new CorpusVectorStore(repository, PROFILE, text -> new float[]{1, 0, 0});
        var rewriter = mock(QueryRewriter.class); when(rewriter.doQueryRewrite("需要什么材料")).thenReturn("申请材料");
        ChatModel model = mock(ChatModel.class);
        when(model.stream(any(org.springframework.ai.chat.prompt.Prompt.class))).thenReturn(Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("合成样本要求甲表 [E1]"))))));
        var app = new PolicyApp(model, MessageWindowChatMemory.builder().build(), new PolicyEvidenceService(store, rewriter, 5, 0.6));
        var events = app.streamAnswer("需要什么材料", "synthetic-answer", model).collectList().block();
        assertEquals("sources", events.getFirst().event());
        assertTrue(events.getLast().data().toString().contains("[E1]"));
        assertTrue(events.getFirst().data().toString().contains("rawSha256"));
        verify(model).stream(any(org.springframework.ai.chat.prompt.Prompt.class));
        assertThrows(IllegalArgumentException.class, () -> store.similaritySearch(SearchRequest.builder().query("材料").filterExpression("region == '110000'").build()));
    }

    @Test void pgConfigurationSelectsPersistentStoreWithoutLoadingLegacyDocumentsOrCallingModels() {
        var model = mock(org.springframework.ai.embedding.EmbeddingModel.class);
        var dataSource = new org.springframework.jdbc.datasource.DriverManagerDataSource();
        String port = System.getenv().getOrDefault("POLICY_INGEST_DB_PORT", "55432");
        dataSource.setUrl("jdbc:postgresql://127.0.0.1:" + port + "/policy_agent_local_test");
        dataSource.setUsername("policy_dev");
        dataSource.setPassword(System.getenv().getOrDefault("POLICY_INGEST_DB_PASSWORD", "policy_local_dev"));
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(PolicyCorpusConfiguration.class, com.xinhuo.boaiagent.rag.PolicyVectorStoreConfig.class)
                .withBean(javax.sql.DataSource.class, () -> dataSource)
                .withBean("dashscopeEmbeddingModel", org.springframework.ai.embedding.EmbeddingModel.class, () -> model)
                .withPropertyValues("policy.retrieval.store=pgvector", "policy.corpus.embedding.profile-id=synthetic-config",
                        "policy.corpus.embedding.provider=dashscope", "policy.corpus.embedding.model=synthetic-embedding",
                        "policy.corpus.embedding.revision=test-v1", "policy.corpus.embedding.dimensions=3",
                        "spring.ai.dashscope.embedding.options.model=synthetic-embedding")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertInstanceOf(CorpusVectorStore.class, context.getBean("policyVectorStore"));
                    assertTrue(context.getBeansOfType(org.springframework.boot.ApplicationRunner.class).isEmpty());
                    verifyNoInteractions(model);
                });
    }

    @Test void keywordRetrievalFindsTransitionBelowVectorThresholdAndExpandsOnlyItsPublishedArticle() throws Exception {
        Path manifest = manifest("hybrid", "2026-12-14T10:00:00+08:00",
                "第五条 线下申领：</p><p>应提交示例材料甲。</p><p>第十三条 旧办法废止，原享受期未满继续至期满。");
        index(manifest);
        var store = new CorpusVectorStore(repository, PROFILE, text -> new float[]{0, 1, 0});
        assertTrue(store.similaritySearch(SearchRequest.builder().query("旧办法").topK(3).similarityThreshold(0.6).build()).isEmpty());
        var documents = store.hybridSearch("旧办法还能继续领取吗", SearchRequest.builder().query("旧办法").topK(3).similarityThreshold(0.6).build());
        assertTrue(documents.stream().anyMatch(document -> document.getText().contains("原享受期未满")));
        var material = repository.searchKeywords(PROFILE, new String[]{"第五条"}, 1);
        var expanded = repository.expandSections(PROFILE, material, 12);
        assertTrue(expanded.stream().anyMatch(document -> document.getText().contains("示例材料甲")));
        assertFalse(expanded.stream().anyMatch(document -> document.getText().contains("第十三条")));
        index(manifest("hybrid-new", "2026-12-15T10:00:00+08:00", "新版本已替换旧内容，此处仅用于验证发布指针隔离。"));
        assertTrue(repository.searchKeywords(PROFILE, new String[]{"原享受期未满"}, 3).isEmpty());
    }
}
