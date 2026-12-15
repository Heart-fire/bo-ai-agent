package com.xinhuo.policycrawler.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 抓取任务异步执行器：HTTP 启动接口立即返回 runId，后台执行 pipeline。 */
@Configuration
public class CollectorExecutorConfiguration {
    @Bean(destroyMethod = "shutdownNow")
    ExecutorService collectorExecutor() {
        AtomicInteger seq = new AtomicInteger();
        return Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "collector-run-" + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }
}
