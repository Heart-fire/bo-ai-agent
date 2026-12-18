package io.github.heartfire.policytong.crawler.service;

import io.github.heartfire.policytong.crawler.config.CollectorExecutorConfiguration;
import io.github.heartfire.policytong.crawler.config.CrawlResourceSettings;
import io.github.heartfire.policytong.crawler.dao.mapper.CrawlScheduleMapper;
import io.github.heartfire.policytong.crawler.domain.CrawlModels;
import jakarta.annotation.PostConstruct;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/** 调度与资源控制配置：单行配置读写、保存后实时应用并发与请求间隔。 */
@Service
public class ScheduleConfigService {
    /** 北京列表接口每页约 15 条，定时全量按页数换算目标条数（默认 7 页 ≈ 100 条）。 */
    public static final int PAGE_SIZE = 15;
    public static final int DEFAULT_FULL_CRAWL_PAGES = 7;
    public static final int DEFAULT_CONCURRENT_RUNS = CollectorExecutorConfiguration.DEFAULT_CONCURRENCY;
    public static final int DEFAULT_REQUEST_INTERVAL_MS = 200;
    private static final int MAX_FULL_CRAWL_PAGES = 666;

    public record UpdateRequest(Boolean scheduledEnabled, String scheduleTime, Integer fullCrawlPages,
                                Boolean vectorAutoTrigger, Integer maxConcurrentRuns, Integer requestIntervalMs) { }

    private final CrawlScheduleMapper mapper;
    private final CrawlResourceSettings resources;
    private final ThreadPoolExecutor executor;

    public ScheduleConfigService(CrawlScheduleMapper mapper, CrawlResourceSettings resources, ThreadPoolExecutor executor) {
        this.mapper = mapper;
        this.resources = resources;
        this.executor = executor;
    }

    public CrawlModels.ScheduleConfig current() {
        var config = mapper.get();
        if (config != null) return config;
        return new CrawlModels.ScheduleConfig(1, false, "00:00", DEFAULT_FULL_CRAWL_PAGES, false,
                DEFAULT_CONCURRENT_RUNS, DEFAULT_REQUEST_INTERVAL_MS, null, null, null);
    }

    @PostConstruct
    public void applyOnStartup() {
        try {
            applyResources(current());
        } catch (Exception ignored) {
            // 启动早期数据库尚未就绪时保持默认值，保存配置或下次调度时生效
        }
    }

    public CrawlModels.ScheduleConfig update(UpdateRequest request) {
        var cur = current();
        boolean enabled = request.scheduledEnabled() != null ? request.scheduledEnabled() : cur.scheduledEnabled();
        String time = request.scheduleTime() != null && !request.scheduleTime().isBlank()
                ? request.scheduleTime().strip() : cur.scheduleTime();
        if (!time.matches("^([01][0-9]|2[0-3]):[0-5][0-9]$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "执行时间格式需为 HH:mm");
        }
        int pages = request.fullCrawlPages() != null ? request.fullCrawlPages() : cur.fullCrawlPages();
        if (pages < 1 || pages > MAX_FULL_CRAWL_PAGES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "抓取页数需为 1 至 " + MAX_FULL_CRAWL_PAGES);
        }
        boolean auto = request.vectorAutoTrigger() != null ? request.vectorAutoTrigger() : cur.vectorAutoTrigger();
        int concurrency = request.maxConcurrentRuns() != null ? request.maxConcurrentRuns() : cur.maxConcurrentRuns();
        if (concurrency < 1 || concurrency > CollectorExecutorConfiguration.MAX_CONCURRENCY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "并发任务数需为 1 至 " + CollectorExecutorConfiguration.MAX_CONCURRENCY);
        }
        int interval = request.requestIntervalMs() != null ? request.requestIntervalMs() : cur.requestIntervalMs();
        if (interval < 0 || interval > 60_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求间隔需为 0 至 60000 毫秒");
        }
        mapper.upsert(new CrawlModels.ScheduleConfig(1, enabled, time, pages, auto, concurrency, interval,
                cur.lastScheduledDate(), cur.lastScheduledRunId(), OffsetDateTime.now()));
        var updated = current();
        applyResources(updated);
        return updated;
    }

    public void applyResources(CrawlModels.ScheduleConfig config) {
        resources.setRequestIntervalMs(config.requestIntervalMs());
        CollectorExecutorConfiguration.applyConcurrency(executor, config.maxConcurrentRuns());
    }

    public void markScheduled(LocalDate date, Long runId) {
        mapper.markScheduled(date, runId);
    }

    public Map<String, Object> toView(CrawlModels.ScheduleConfig c) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("scheduledEnabled", c.scheduledEnabled());
        view.put("scheduleTime", c.scheduleTime());
        view.put("fullCrawlPages", c.fullCrawlPages());
        view.put("vectorAutoTrigger", c.vectorAutoTrigger());
        view.put("maxConcurrentRuns", c.maxConcurrentRuns());
        view.put("requestIntervalMs", c.requestIntervalMs());
        view.put("lastScheduledDate", c.lastScheduledDate());
        view.put("lastScheduledRunId", c.lastScheduledRunId());
        view.put("pageSize", PAGE_SIZE);
        view.put("estimatedLimit", c.fullCrawlPages() * PAGE_SIZE);
        view.put("updatedAt", c.updatedAt());
        return view;
    }
}
