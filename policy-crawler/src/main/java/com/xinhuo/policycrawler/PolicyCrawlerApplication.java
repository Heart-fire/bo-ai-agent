package com.xinhuo.policycrawler;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** policy-crawler 独立 Spring Boot 启动类；默认端口 8124，与 bo-ai-agent 8123 分离。 */
@SpringBootApplication
@EnableScheduling
public class PolicyCrawlerApplication {
    public static void main(String[] args) {
        SpringApplication.run(PolicyCrawlerApplication.class, args);
    }
}
