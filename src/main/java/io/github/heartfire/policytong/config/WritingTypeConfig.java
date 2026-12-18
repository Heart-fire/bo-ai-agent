package io.github.heartfire.policytong.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(WritingTypeProperties.class)
public class WritingTypeConfig {
    @Bean
    WritingTypeCatalog writingTypeCatalog(WritingTypeProperties properties) {
        return new WritingTypeCatalog(properties);
    }
}
