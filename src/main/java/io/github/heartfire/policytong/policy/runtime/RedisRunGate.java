package io.github.heartfire.policytong.policy.runtime;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** 管理短期运行名额，不代替持久任务记录。 */
public final class RedisRunGate {
    private static final DefaultRedisScript<Long> ACQUIRE = new DefaultRedisScript<>("""
            local t = redis.call('TIME')
            local now = t[1] * 1000 + math.floor(t[2] / 1000)
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
            if redis.call('EXISTS', KEYS[2]) == 1 then return -1 end
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[2]) then return -2 end
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[3])
            redis.call('ZADD', KEYS[1], now + tonumber(ARGV[3]), ARGV[1])
            redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[3]) * 2)
            redis.call('HSET', KEYS[3], 'status', 'RUNNING', 'started_at', now, 'updated_at', now)
            redis.call('PEXPIRE', KEYS[3], ARGV[4])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> RENEW = new DefaultRedisScript<>("""
            local t = redis.call('TIME')
            local now = t[1] * 1000 + math.floor(t[2] / 1000)
            local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if redis.call('GET', KEYS[2]) ~= ARGV[1] or not score or tonumber(score) <= now then return 0 end
            redis.call('PEXPIRE', KEYS[2], ARGV[2])
            redis.call('ZADD', KEYS[1], now + tonumber(ARGV[2]), ARGV[1])
            redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]) * 2)
            redis.call('HSET', KEYS[3], 'updated_at', now)
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) == ARGV[1] then redis.call('DEL', KEYS[2]) end
            redis.call('ZREM', KEYS[1], ARGV[1])
            redis.call('HSET', KEYS[3], 'status', ARGV[2])
            redis.call('PEXPIRE', KEYS[3], ARGV[3])
            return 1
            """, Long.class);

    public record Lease(String runId, String sessionKey) { }
    public static final class Busy extends RuntimeException {
        private final String code;
        Busy(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }

    private final StringRedisTemplate redis;
    private final String prefix;
    private final int maxRuns;
    private final Duration leaseDuration;
    private final Duration statusRetention = Duration.ofHours(24);

    public RedisRunGate(StringRedisTemplate redis, String prefix, int maxRuns, Duration leaseDuration) {
        if (maxRuns < 1 || leaseDuration.toMillis() < 100) {
            throw new IllegalArgumentException("并发数需为正数，租约至少为 100 毫秒");
        }
        this.redis = redis;
        this.prefix = prefix;
        this.maxRuns = maxRuns;
        this.leaseDuration = leaseDuration;
    }

    public Lease acquire(String conversationId) {
        try {
            String key = prefix + ":session:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(conversationId.getBytes(StandardCharsets.UTF_8)));
            var lease = new Lease(UUID.randomUUID().toString(), key);
            Long result = redis.execute(ACQUIRE, keys(lease), lease.runId(), String.valueOf(maxRuns),
                    String.valueOf(leaseDuration.toMillis()), String.valueOf(statusRetention.toMillis()));
            if (Long.valueOf(-1).equals(result)) throw new Busy("CONVERSATION_BUSY");
            if (!Long.valueOf(1).equals(result)) throw new Busy("CAPACITY_REACHED");
            return lease;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean renew(Lease lease) {
        return Long.valueOf(1).equals(redis.execute(RENEW, keys(lease), lease.runId(), String.valueOf(leaseDuration.toMillis())));
    }

    public void release(Lease lease, String status) {
        redis.execute(RELEASE, keys(lease), lease.runId(), status, String.valueOf(statusRetention.toMillis()));
    }

    public long heartbeatMillis() { return Math.max(50, leaseDuration.toMillis() / 3); }

    private List<String> keys(Lease lease) {
        return List.of(prefix + ":active", lease.sessionKey(), prefix + ":run:" + lease.runId());
    }
}
