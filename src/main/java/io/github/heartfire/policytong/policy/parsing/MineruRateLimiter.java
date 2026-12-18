package io.github.heartfire.policytong.policy.parsing;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * MinerU 官方频控的进程内限流：提交 50 个/分钟（单用户日上限 5000）、取结果 1000 次/分钟。
 * 多实例部署时仅保证单实例不超限；跨实例需要外部计数。
 */
public final class MineruRateLimiter {
    public static final int DEFAULT_SUBMIT_PER_MINUTE = 50;
    public static final int DEFAULT_POLL_PER_MINUTE = 1_000;
    public static final int DEFAULT_DAILY_SUBMIT_LIMIT = 5_000;

    private final int submitPerMinute;
    private final int pollPerMinute;
    private final int dailySubmitLimit;
    private final long windowNanos;
    private final Deque<Long> submitTimes = new ArrayDeque<>();
    private final Deque<Long> pollTimes = new ArrayDeque<>();
    private LocalDate day = LocalDate.now();
    private int dailySubmits;

    public MineruRateLimiter() {
        this(DEFAULT_SUBMIT_PER_MINUTE, DEFAULT_POLL_PER_MINUTE, DEFAULT_DAILY_SUBMIT_LIMIT, Duration.ofMinutes(1));
    }

    public MineruRateLimiter(int submitPerMinute, int pollPerMinute, int dailySubmitLimit, Duration window) {
        if (submitPerMinute < 1 || pollPerMinute < 1 || dailySubmitLimit < 1
                || window == null || window.toNanos() < 1) {
            throw new IllegalArgumentException("MinerU 限流参数必须为正数");
        }
        this.submitPerMinute = submitPerMinute;
        this.pollPerMinute = pollPerMinute;
        this.dailySubmitLimit = dailySubmitLimit;
        this.windowNanos = window.toNanos();
    }

    /** 申请一次提交额度（阻塞等待）；超过每日提交上限时抛出 IllegalStateException。 */
    public synchronized void acquireSubmit() throws InterruptedException {
        while (true) {
            LocalDate today = LocalDate.now();
            if (!today.equals(day)) {
                day = today;
                dailySubmits = 0;
            }
            if (dailySubmits >= dailySubmitLimit) {
                throw new IllegalStateException("MinerU 每日提交文件数已达上限");
            }
            long now = System.nanoTime();
            prune(submitTimes, now);
            if (submitTimes.size() < submitPerMinute) {
                submitTimes.addLast(now);
                dailySubmits++;
                return;
            }
            waitMillis(submitTimes, now);
        }
    }

    /** 申请一次轮询额度（阻塞等待）。 */
    public synchronized void acquirePoll() throws InterruptedException {
        while (true) {
            long now = System.nanoTime();
            prune(pollTimes, now);
            if (pollTimes.size() < pollPerMinute) {
                pollTimes.addLast(now);
                return;
            }
            waitMillis(pollTimes, now);
        }
    }

    private void prune(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() >= windowNanos) {
            times.pollFirst();
        }
    }

    private void waitMillis(Deque<Long> times, long now) throws InterruptedException {
        long waitNanos = times.isEmpty() ? 1_000_000L : times.peekFirst() + windowNanos - now;
        long millis = Math.max(1, Math.min(1_000L, waitNanos / 1_000_000L));
        wait(millis);
    }
}
