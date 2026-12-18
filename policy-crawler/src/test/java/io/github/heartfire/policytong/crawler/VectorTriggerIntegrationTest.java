package io.github.heartfire.policytong.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import io.github.heartfire.policytong.crawler.service.CollectorAdminService;
import io.github.heartfire.policytong.crawler.service.CrawlRunService;
import io.github.heartfire.policytong.crawler.service.VectorTriggerService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 后台向量更新：主应用 HTTP 2xx 不等于发布成功，必须回查 verified 并保存逐条核验结果。 */
@EnabledIfEnvironmentVariable(named = "POLICY_CRAWL_TEST_DB", matches = "true")
@SpringBootTest(classes = PolicyCrawlerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
class VectorTriggerIntegrationTest {
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static final AtomicReference<String> LAST_REQUEST = new AtomicReference<>("");
    private static final AtomicReference<Integer> RESPONSE_STATUS = new AtomicReference<>(200);
    private static final AtomicReference<String> RESPONSE_BODY = new AtomicReference<>("{}");
    private static final HttpServer AGENT = startAgent();

    private static HttpServer startAgent() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/ai/internal/policy-crawler/vector-trigger", exchange -> {
                REQUESTS.incrementAndGet();
                LAST_REQUEST.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = RESPONSE_BODY.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(RESPONSE_STATUS.get(), bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeAll
    static void stopAgent() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> AGENT.stop(0)));
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String port = System.getenv().getOrDefault("POLICY_CRAWL_DB_PORT", "55432");
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://127.0.0.1:" + port + "/policy_crawl_test");
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("POLICY_CRAWL_DB_USER", "policy_dev"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("POLICY_CRAWL_DB_PASSWORD", "policy_local_dev"));
        registry.add("policy.agent.base-url", () -> "http://127.0.0.1:" + AGENT.getAddress().getPort() + "/api");
        registry.add("policy.agent.internal-token", () -> "test-internal-token");
    }

    @Autowired CrawlRunService runs;
    @Autowired VectorTriggerService vectorTrigger;
    @Autowired CollectorAdminService admin;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE policy_crawl.crawl_run CASCADE");
        REQUESTS.set(0);
        LAST_REQUEST.set("");
        RESPONSE_STATUS.set(200);
        RESPONSE_BODY.set("{}");
    }

    @Test
    void verifiedResultIsSuccessAndPersistsPerTargetPublication() throws Exception {
        RESPONSE_BODY.set("""
                {"status":"VERIFIED","verified":true,"message":"目标政策全部索引且元数据一致",
                 "publicationSummary":{"targets":1,"published":1,"notIndexed":0,"metadataMismatch":0,"verified":true},
                 "publication":[{"externalId":"4400940","found":true,"indexed":true,"metadataMatches":true,
                                 "reason":"PUBLISHED","abolitionDate":"2026-12-31","validityStatus":"INVALID"}]}
                """);
        var run = finishedRun("vt-success-001");
        vectorTrigger.triggerManual(run);
        var done = awaitVectorDone(run.id());
        assertEquals("SUCCESS", done.vectorStatus());
        assertNull(done.vectorError());
        JsonNode result = mapper.readTree(done.vectorResult());
        assertEquals("PUBLISHED", result.path("publication").get(0).path("reason").asText());
        assertEquals("2026-12-31", result.path("publication").get(0).path("abolitionDate").asText());
        assertEquals(1, REQUESTS.get());
        JsonNode payload = mapper.readTree(LAST_REQUEST.get());
        assertEquals("capture/beijing-gov-policy/vt-success-001/manifest.jsonl", payload.path("manifestKey").asText());
        assertEquals("capture/beijing-gov-policy/vt-success-001/changes.json", payload.path("changesKey").asText());
        // 管理后台批次详情直接返回逐条发布结果
        JsonNode detail = mapper.valueToTree(admin.batchDetail("bjpolicy", run.id()));
        assertEquals("PUBLISHED", detail.path("vectorResult").path("publication").get(0).path("reason").asText());
    }

    @Test
    void http200ButVerificationFailedIsRecordedAsFailedWithoutRetry() throws Exception {
        RESPONSE_BODY.set("""
                {"status":"FAILED","verified":false,"message":"发布核验未通过：元数据不一致 1 条",
                 "publicationSummary":{"targets":1,"published":0,"notIndexed":0,"metadataMismatch":1,"verified":false},
                 "publication":[{"externalId":"4400940","found":true,"indexed":true,"metadataMatches":false,
                                 "reason":"METADATA_MISMATCH","abolitionDate":"2026-12-31","validityStatus":"INVALID"}]}
                """);
        var run = finishedRun("vt-failed-001");
        vectorTrigger.triggerManual(run);
        var done = awaitVectorDone(run.id());
        assertEquals("FAILED", done.vectorStatus());
        assertTrue(done.vectorError().contains("元数据不一致"));
        JsonNode result = mapper.readTree(done.vectorResult());
        assertEquals("METADATA_MISMATCH", result.path("publication").get(0).path("reason").asText());
        assertEquals(1, REQUESTS.get(), "业务核验失败不应按网络错误重试");
    }

    @Test
    void legacy2xxWithoutVerificationIsNotTreatedAsSuccess() throws Exception {
        RESPONSE_BODY.set("{\"status\":\"SUCCESS\",\"imported\":1}");
        var run = finishedRun("vt-legacy-001");
        vectorTrigger.triggerManual(run);
        var done = awaitVectorDone(run.id());
        assertEquals("FAILED", done.vectorStatus());
        assertTrue(done.vectorError().contains("发布核验结果"));
        assertEquals(1, REQUESTS.get());
    }

    private CrawlModels.Run finishedRun(String batchId) {
        var run = runs.start(new CrawlRunService.StartRunRequest("bjpolicy", batchId, "MANUAL", 10, null, null, "tester"));
        String report = "{\"manifestKey\":\"capture/beijing-gov-policy/" + batchId + "/manifest.jsonl\"}";
        assertTrue(runs.finish(run.id(), "SUCCESS", report, null, null));
        return runs.findRun(run.id()).orElseThrow();
    }

    private CrawlModels.Run awaitVectorDone(Long id) throws Exception {
        for (int i = 0; i < 100; i++) {
            var run = runs.findRun(id).orElseThrow();
            if (!"TRIGGERING".equals(run.vectorStatus()) && !"NONE".equals(run.vectorStatus())) return run;
            Thread.sleep(50);
        }
        fail("向量触发未在预期时间内结束");
        return null;
    }
}
