package io.github.heartfire.policytong.policy.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** 记录 Agent 运行观测指标：traceId、模式、模型、状态、耗时、输出字符数；日志 + Redis 计数，不阻塞主流程。 */
@Component
public final class RunMetricsRecorder {
    private static final Logger log = LoggerFactory.getLogger(RunMetricsRecorder.class);
    private static final String PREFIX = "policy:metrics:";
    private final StringRedisTemplate redis;

    public record RunObservation(String traceId, Map<String, String> attributes, String outcome,
                                 long durationMs, long outputChars) { }

    public RunMetricsRecorder(StringRedisTemplate redis) { this.redis = redis; }

    public void record(RunObservation observation) {
        String mode = observation.attributes().getOrDefault("mode", "unknown");
        String model = observation.attributes().getOrDefault("model", "unknown");
        log.info("run.finish traceId={} mode={} model={} outcome={} durationMs={} outputChars={}",
                observation.traceId(), mode, model, observation.outcome(),
                observation.durationMs(), observation.outputChars());
        try {
            increment("runs:total", 1);
            increment("runs:status:" + safe(observation.outcome(), 32), 1);
            increment("modes:" + safe(mode, 32), 1);
            increment("models:" + safe(model, 80), 1);
            increment("duration:sum_ms", observation.durationMs());
            increment("chars:output:sum", observation.outputChars());
            String writingType = observation.attributes().get("writingType");
            if (writingType != null && !writingType.isBlank()) increment("writing-types:" + safe(writingType, 32), 1);
            String endpoint = observation.attributes().get("endpoint");
            if (endpoint != null && !endpoint.isBlank()) increment("endpoints:" + safe(endpoint, 60), 1);
        } catch (RuntimeException e) {
            log.warn("run.metrics.redis_failed reason={}", e.getClass().getSimpleName());
        }
    }

    public void recordRejected(String code) {
        log.warn("run.rejected reason={}", code);
        try {
            increment("runs:rejected", 1);
            increment("rejects:" + safe(code, 40), 1);
        } catch (RuntimeException e) {
            log.warn("run.metrics.redis_failed reason={}", e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        try (Cursor<String> cursor = redis.scan(
                ScanOptions.scanOptions().match(PREFIX + "*").count(200).build())) {
            while (cursor.hasNext()) {
                String key = cursor.next();
                String value = redis.opsForValue().get(key);
                out.put(key.substring(PREFIX.length()), value);
            }
        } catch (RuntimeException e) {
            out.put("error", "metrics_unavailable");
        }
        out.put("collectedAt", Instant.now().toString());
        return out;
    }

    private void increment(String metric, long delta) {
        if (delta == 0) return;
        redis.opsForValue().increment(PREFIX + metric, delta);
    }

    private static String safe(String value, int max) {
        if (value == null) return "unknown";
        String cleaned = value.replaceAll("[^A-Za-z0-9_./\\-]", "_");
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned;
    }
}
