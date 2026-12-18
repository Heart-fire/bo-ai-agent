package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.observability.RunMetricsRecorder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 运行观测统计（需登录）；数据来自 Redis 计数键 policy:metrics:*。 */
@RestController
@RequestMapping("/ai/observability")
public class ObservabilityController {
    private final RunMetricsRecorder metrics;

    public ObservabilityController(RunMetricsRecorder metrics) { this.metrics = metrics; }

    @GetMapping("/stats")
    public Map<String, Object> stats() { return metrics.stats(); }
}
