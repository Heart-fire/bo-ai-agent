package io.github.heartfire.policytong.policy.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 审计写入失败不应阻断认证，但必须落日志便于补偿排查。 */
public final class AuthAuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AuthAuditLogger.class);
    private final AuthStore store;

    public AuthAuditLogger(AuthStore store) { this.store = store; }

    public void record(String eventType, java.util.UUID userId, String username, String ip, String detail) {
        try {
            store.recordEvent(new AuthEvent(eventType, userId, safe(username, 64), safe(ip, 64), safe(detail, 120)));
        } catch (RuntimeException e) {
            log.warn("认证审计写入失败 event={} reason={}", eventType, e.getClass().getSimpleName());
        }
    }

    private static String safe(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }
}
