package io.github.heartfire.policytong.policy.chat;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class PolicyChatConfiguration {
    @Bean PolicyChatRepository policyChatRepository(DataSource dataSource) {
        return new PolicyChatRepository(dataSource::getConnection);
    }

    @Bean PolicyChatService policyChatService(PolicyChatRepository repository) {
        return new PolicyChatService(repository);
    }
}
