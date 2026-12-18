package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.ingestion.PolicyVectorTriggerService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/** 内部接口：仅政策抓取服务调用，使用共享 Token 鉴权，不走管理员会话。 */
@RestController
@RequestMapping("/ai/internal/policy-crawler")
public class PolicyVectorTriggerController {
    private final PolicyVectorTriggerService service;
    private final String internalToken;

    public PolicyVectorTriggerController(PolicyVectorTriggerService service,
                                         @Value("${policy.crawler.internal-token:}") String internalToken) {
        this.service = service;
        this.internalToken = internalToken;
    }

    public record TriggerRequest(String location, String manifestKey, String changesKey) { }

    @PostMapping("/vector-trigger")
    public ResponseEntity<Map<String, Object>> trigger(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestBody TriggerRequest request) {
        if (internalToken == null || internalToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "FAILED", "message", "主应用未配置 POLICY_INTERNAL_TOKEN"));
        }
        if (token == null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                internalToken.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("status", "FAILED", "message", "内部 Token 校验失败"));
        }
        try {
            return ResponseEntity.ok(service.trigger(request.location(), request.manifestKey(), request.changesKey()));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode())
                    .body(Map.of("status", "FAILED", "message", e.getReason() == null ? "向量入库失败" : e.getReason()));
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "更新清单或采集数据无效" : e.getMessage();
            if (message.length() > 300) message = message.substring(0, 300);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("status", "FAILED", "message", message));
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (message.length() > 300) message = message.substring(0, 300);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("status", "FAILED", "message", message));
        }
    }
}
