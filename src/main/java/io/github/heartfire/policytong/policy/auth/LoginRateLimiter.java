package io.github.heartfire.policytong.policy.auth;

import io.github.heartfire.policytong.policy.document.CorpusFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;
import java.util.Locale;

/**
 * 基于 Redis Lua 的登录/注册限流：固定窗口原子自增+过期。
 * Redis 不可用时降级放行并记录告警，避免认证完全不可用；生产可改为 fail-closed。
 */
public final class LoginRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(LoginRateLimiter.class);
    private static final DefaultRedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) "
                    + "if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end "
                    + "return c", Long.class);
    private static final String FAIL_USER = "policy:auth:fail:user:";
    private static final String FAIL_IP = "policy:auth:fail:ip:";
    private static final String REG_IP = "policy:auth:reg:ip:";

    private final StringRedisTemplate redis;
    private final AuthSecurityProperties properties;

    public LoginRateLimiter(StringRedisTemplate redis, AuthSecurityProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public void checkLoginAllowed(String username, String ip) {
        try {
            long userCount = parse(redis.opsForValue().get(userKey(username)));
            long ipCount = parse(redis.opsForValue().get(ipKey(ip)));
            if (userCount >= maxFailures() || ipCount >= maxFailures()) {
                throw new AuthFailure(429, "TOO_MANY_ATTEMPTS",
                        "登录尝试次数过多，请 " + properties.getLockMinutes() + " 分钟后再试");
            }
        } catch (AuthFailure e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("登录限流不可用，本次放行 reason={}", e.getClass().getSimpleName());
        }
    }

    public void recordLoginFailure(String username, String ip) {
        int seconds = Math.max(1, properties.getLockMinutes()) * 60;
        try {
            increment(userKey(username), seconds);
            increment(ipKey(ip), seconds);
        } catch (RuntimeException e) {
            log.warn("登录失败计数写入失败 reason={}", e.getClass().getSimpleName());
        }
    }

    public void clearLoginFailures(String username) {
        try {
            redis.delete(userKey(username));
        } catch (RuntimeException e) {
            log.warn("登录失败计数清理失败 reason={}", e.getClass().getSimpleName());
        }
    }

    public void checkRegisterAllowed(String ip) {
        try {
            Long count = increment(REG_IP + hash(ip), 3600);
            if (count != null && count > Math.max(1, properties.getRegisterMaxPerHour())) {
                throw new AuthFailure(429, "REGISTER_TOO_FREQUENT", "注册过于频繁，请稍后再试");
            }
        } catch (AuthFailure e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("注册限流不可用，本次放行 reason={}", e.getClass().getSimpleName());
        }
    }

    private Long increment(String key, int ttlSeconds) {
        return redis.execute(INCR_WITH_TTL, List.of(key), String.valueOf(ttlSeconds));
    }

    private int maxFailures() {
        return Math.max(1, properties.getLoginMaxFailures());
    }

    private static String userKey(String username) {
        return FAIL_USER + hash(username == null ? "" : username.trim().toLowerCase(Locale.ROOT));
    }

    private static String ipKey(String ip) {
        return FAIL_IP + hash(ip == null ? "unknown" : ip);
    }

    private static String hash(String value) {
        return CorpusFiles.hash(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static long parse(String value) {
        if (value == null || value.isBlank()) return 0;
        try { return Long.parseLong(value); } catch (NumberFormatException e) { return 0; }
    }
}
