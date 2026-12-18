package io.github.heartfire.policytong.crawler.config;

import io.github.heartfire.policytong.crawler.manifest.CrawlArtifacts;
import io.github.heartfire.policytong.crawler.site.bjpolicy.BeijingConfig;
import io.github.heartfire.policytong.crawler.site.bjpolicy.BeijingPolicyAdapter;
import io.github.heartfire.policytong.crawler.site.bjpolicy.HttpTransport;
import io.github.heartfire.policytong.crawler.site.bjpolicy.JdkHttpTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BeijingPolicyConfiguration {
    @Bean
    BeijingConfig beijingConfig(
            @Value("${crawler.bjpolicy.list-url:https://www.beijing.gov.cn/zhengce/ztfl/list}") String listUrl,
            @Value("${crawler.bjpolicy.allowed-host:www.beijing.gov.cn}") String allowedHost,
            @Value("${crawler.bjpolicy.interval-min-ms:200}") long intervalMinMs,
            @Value("${crawler.bjpolicy.interval-max-ms:500}") long intervalMaxMs,
            @Value("${crawler.bjpolicy.timeout-ms:60000}") long timeoutMs,
            @Value("${crawler.bjpolicy.max-attachments-per-page:20}") int maxAttachmentsPerPage,
            @Value("${crawler.bjpolicy.max-attachment-bytes:20000000}") long maxAttachmentBytes) {
        return new BeijingConfig(listUrl, allowedHost, intervalMinMs, intervalMaxMs, timeoutMs,
                maxAttachmentsPerPage, maxAttachmentBytes);
    }

    @Bean
    HttpTransport beijingHttpTransport(BeijingConfig config, CrawlResourceSettings resourceSettings) {
        return new JdkHttpTransport(config, resourceSettings::requestIntervalMs, resourceSettings::requestIntervalMs);
    }

    @Bean
    BeijingPolicyAdapter beijingPolicyAdapter(BeijingConfig config, HttpTransport transport, CrawlArtifacts artifacts,
                                              CrawlResourceSettings resourceSettings) {
        return new BeijingPolicyAdapter(config, transport, artifacts, new io.github.heartfire.policytong.crawler.site.bjpolicy.BeijingPolicyParser(),
                resourceSettings::requestIntervalMs);
    }
}
