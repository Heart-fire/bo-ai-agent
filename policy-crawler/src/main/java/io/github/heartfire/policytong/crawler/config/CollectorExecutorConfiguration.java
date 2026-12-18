package io.github.heartfire.policytong.crawler.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 抓取任务异步执行器：HTTP 启动接口立即返回 runId，后台执行 pipeline；并发数可由调度配置动态调整。 */
@Configuration
public class CollectorExecutorConfiguration {
    public static final int DEFAULT_CONCURRENCY = 2;
    public static final int MAX_CONCURRENCY = 8;

    @Bean(destroyMethod = "shutdownNow")
    ThreadPoolExecutor collectorExecutor() {
        AtomicInteger seq = new AtomicInteger();
        return new ThreadPoolExecutor(DEFAULT_CONCURRENCY, DEFAULT_CONCURRENCY, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, "collector-run-" + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** 动态调整线程池并发数（先放大再调 core，缩小时先降 core 再降 max）。 */
    public static void applyConcurrency(ThreadPoolExecutor executor, int concurrency) {
        int size = Math.max(1, Math.min(concurrency, MAX_CONCURRENCY));
        if (size >= executor.getMaximumPoolSize()) {
            executor.setMaximumPoolSize(size);
            executor.setCorePoolSize(size);
        } else {
            executor.setCorePoolSize(size);
            executor.setMaximumPoolSize(size);
        }
    }
}
