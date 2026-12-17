package com.xinhuo.policycrawler.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xinhuo.policycrawler.domain.CrawlModels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** 向量入库触发：抓取完成后调用主应用内部接口，把当前批次 manifest 导入向量库。 */
@Service
public class VectorTriggerService {
    private static final Logger log = LoggerFactory.getLogger(VectorTriggerService.class);

    private final CrawlRunService runs;
    private final ScheduleConfigService schedule;
    private final ExecutorService executor;
    private final ObjectMapper mapper;
    private final String agentBaseUrl;
    private final String internalToken;
    private final String storageLocation;
    private final HttpClient http;

    public VectorTriggerService(CrawlRunService runs, ScheduleConfigService schedule, ExecutorService executor,
                                ObjectMapper mapper,
                                @Value("${policy.agent.base-url:http://127.0.0.1:8123/api}") String agentBaseUrl,
                                @Value("${policy.agent.internal-token:}") String internalToken,
                                @Value("${crawler.storage.location:minio://policy-corpus/corpus}") String storageLocation) {
        this.runs = runs;
        this.schedule = schedule;
        this.executor = executor;
        this.mapper = mapper;
        this.agentBaseUrl = agentBaseUrl;
        this.internalToken = internalToken;
        this.storageLocation = storageLocation;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    /** 自动触发开关打开时，抓取结束后异步触发向量入库。 */
    public void maybeAutoTrigger(Long runId) {
        try {
            if (!schedule.current().vectorAutoTrigger()) return;
            var run = runs.findRun(runId).orElse(null);
            if (run == null || !List.of("SUCCESS", "PARTIAL").contains(run.status())) return;
            startAsync(run);
        } catch (Exception e) {
            log.error("【向量触发】自动触发异常 runId={}", runId, e);
        }
    }

    /** 手动触发：校验批次状态并异步执行。 */
    public synchronized void triggerManual(CrawlModels.Run run) {
        if (!List.of("SUCCESS", "PARTIAL").contains(run.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅抓取成功的批次可以触发向量更新");
        }
        if ("TRIGGERING".equals(run.vectorStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "向量更新正在执行中，请稍候");
        }
        startAsync(run);
    }

    private synchronized void startAsync(CrawlModels.Run run) {
        var latest = runs.findRun(run.id()).orElse(run);
        if ("TRIGGERING".equals(latest.vectorStatus())) return;
        String manifestKey = extractManifestKey(latest.reportJson());
        if (manifestKey == null) {
            runs.updateVectorStatus(latest.id(), "FAILED", "该批次未生成采集清单", OffsetDateTime.now());
            return;
        }
        runs.updateVectorStatus(latest.id(), "TRIGGERING", null, OffsetDateTime.now());
        try {
            executor.submit(() -> doCall(latest.id(), manifestKey));
        } catch (RejectedExecutionException e) {
            runs.updateVectorStatus(latest.id(), "FAILED", "抓取执行器繁忙，请稍后重试", OffsetDateTime.now());
        }
    }

    private static final int MAX_ATTEMPTS = 2;
    private static final long RETRY_DELAY_MS = 2000;

    private record CallResult(boolean ok, boolean retryable, String message) { }

    private void doCall(Long runId, String manifestKey) {
        String lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            CallResult result = callMainApp(manifestKey);
            if (result.ok()) {
                runs.updateVectorStatus(runId, "SUCCESS", null, OffsetDateTime.now());
                log.info("【向量触发】成功 runId={} manifestKey={} attempt={}", runId, manifestKey, attempt);
                return;
            }
            lastError = result.message();
            log.warn("【向量触发】第 {} 次失败 runId={} {}（可重试={}）", attempt, runId, lastError, result.retryable());
            if (!result.retryable() || attempt >= MAX_ATTEMPTS) break;
            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                lastError = "向量触发被中断";
                break;
            }
        }
        runs.updateVectorStatus(runId, "FAILED", lastError == null ? "向量触发失败" : lastError, OffsetDateTime.now());
    }

    private CallResult callMainApp(String manifestKey) {
        try {
            if (internalToken == null || internalToken.isBlank()) {
                return new CallResult(false, false, "未配置 POLICY_INTERNAL_TOKEN");
            }
            String url = agentBaseUrl.replaceAll("/+$", "") + "/ai/internal/policy-crawler/vector-trigger";
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("location", storageLocation);
            payload.put("manifestKey", manifestKey);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("Content-Type", "application/json")
                    .header("X-Internal-Token", internalToken)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) return new CallResult(true, false, "");
            String message = "主应用返回 " + status + "：" + abbreviate(response.body(), 300);
            // 429 与 5xx 视为暂时性失败重试一次；401/400 等配置或参数错误不重试
            boolean retryable = status == 429 || (status >= 500 && status < 600);
            return new CallResult(false, retryable, message);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CallResult(false, false, "向量触发被中断");
        } catch (Exception e) {
            String message = abbreviate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 300);
            // 网络异常/超时重试一次
            return new CallResult(false, true, "调用主应用失败：" + message);
        }
    }

    private String extractManifestKey(String reportJson) {
        if (reportJson == null || reportJson.isBlank()) return null;
        try {
            String key = mapper.readTree(reportJson).path("manifestKey").asText(null);
            return key == null || key.isBlank() ? null : key;
        } catch (Exception e) {
            return null;
        }
    }

    private static String abbreviate(String text, int max) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").strip();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
