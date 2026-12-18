package io.github.heartfire.policytong.policy.parsing;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class MineruRateLimiterTest {
    @Test
    void blocksWhenWindowQuotaExhaustedAndReleasesAfterWindow() throws Exception {
        var limiter = new MineruRateLimiter(2, 2, 10, Duration.ofMillis(120));
        limiter.acquireSubmit();
        limiter.acquireSubmit();
        long start = System.nanoTime();
        limiter.acquireSubmit();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue(elapsedMs >= 40, "第三次提交应等待窗口释放，实际 " + elapsedMs + "ms");
    }

    @Test
    void rejectsSubmitAfterDailyLimit() throws Exception {
        var limiter = new MineruRateLimiter(10, 10, 2, Duration.ofSeconds(1));
        limiter.acquireSubmit();
        limiter.acquireSubmit();
        assertThrows(IllegalStateException.class, limiter::acquireSubmit);
    }

    @Test
    void rejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new MineruRateLimiter(0, 1, 1, Duration.ofSeconds(1)));
    }
}
