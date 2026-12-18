package io.github.heartfire.policytong.policy.ingestion;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 持久验收状态；成功仅表示文件校验通过。 */
public record IngestTask(UUID id, String operationKey, String payload, String status, int attempts,
                         int maxAttempts, UUID leaseToken, OffsetDateTime leaseExpiresAt,
                         String result, String lastErrorCode) {
}
