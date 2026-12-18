package io.github.heartfire.policytong.crawler.config;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/** 运行期可调的抓取资源参数；调度管理保存后立即生效，抓取线程每次请求前读取。 */
@Component
public class CrawlResourceSettings {
    private final AtomicLong requestIntervalMs = new AtomicLong(200);

    public long requestIntervalMs() {
        return requestIntervalMs.get();
    }

    public void setRequestIntervalMs(long ms) {
        requestIntervalMs.set(Math.max(0, ms));
    }
}
