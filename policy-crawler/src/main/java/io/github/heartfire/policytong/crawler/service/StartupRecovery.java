package io.github.heartfire.policytong.crawler.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 启动恢复：抓取/向量触发都是进程内异步任务，重启后把上次遗留的运行中状态收敛为可恢复状态。 */
@Component
public class StartupRecovery {
    private static final Logger log = LoggerFactory.getLogger(StartupRecovery.class);

    private final CrawlRunService runs;

    public StartupRecovery(CrawlRunService runs) {
        this.runs = runs;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        try {
            int count = runs.recoverInterrupted();
            if (count > 0) {
                log.warn("【启动恢复】已将 {} 条上次遗留的运行中任务/向量触发中断状态收敛为可续抓/可重试", count);
            }
        } catch (Exception e) {
            log.warn("【启动恢复】执行失败：{}", e.toString());
        }
    }
}
