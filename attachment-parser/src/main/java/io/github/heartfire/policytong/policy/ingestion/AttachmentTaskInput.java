package io.github.heartfire.policytong.policy.ingestion;

import java.util.UUID;

/** 附件解析任务载荷：定位附件关联与目标向量档位。 */
public record AttachmentTaskInput(String recipeVersion, UUID attachmentId, String profileId) {
    public static final String RECIPE = "attachment-parse-v1";

    public static String operationKey(UUID attachmentId, String rawSha256, String profileId) {
        String scope = profileId == null || profileId.isBlank() ? "parse-only" : profileId.strip();
        return attachmentId + ":" + rawSha256 + ":" + scope + ":" + RECIPE;
    }

    public String normalizedProfileId() {
        return profileId == null || profileId.isBlank() ? "parse-only" : profileId.strip();
    }
}
