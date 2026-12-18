package io.github.heartfire.policytong.config;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
@EnableConfigurationProperties(ChatModelProperties.class)
public class ChatModelRegistryConfig {
    @Bean
    ChatModelRegistry chatModelRegistry(ChatModelProperties properties,
                                        @Qualifier("modelRoute") Map<String, ChatModel> routes) {
        return new ChatModelRegistry(properties, routes);
    }
}
