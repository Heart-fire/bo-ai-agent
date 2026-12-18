package io.github.heartfire.policytong.policy.auth;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.sql.DataSource;

@Configuration
@EnableConfigurationProperties(AuthSecurityProperties.class)
public class AuthConfiguration {
    @Bean AuthStore authStore(DataSource dataSource) {
        return new PolicyAuthRepository(dataSource::getConnection);
    }

    @Bean PasswordHasher passwordHasher() { return new PasswordHasher(); }

    @Bean AuthService authService(AuthStore store, PasswordHasher hasher, AuthSecurityProperties properties) {
        return new AuthService(store, hasher, properties.adminUsernameSet());
    }

    @Bean ApplicationRunner defaultAdminSeeder(AuthService authService, AuthSecurityProperties properties) {
        return args -> {
            String username = properties.getDefaultAdminUsername();
            String password = properties.getDefaultAdminPassword();
            if (username != null && !username.isBlank() && password != null && !password.isBlank()) {
                authService.ensureDefaultAdmin(username, password);
            }
        };
    }

    @Bean LoginRateLimiter loginRateLimiter(StringRedisTemplate redis, AuthSecurityProperties properties) {
        return new LoginRateLimiter(redis, properties);
    }

    @Bean AuthAuditLogger authAuditLogger(AuthStore store) {
        return new AuthAuditLogger(store);
    }

    @Bean AuthSessionFilter authSessionFilter() { return new AuthSessionFilter(); }
}
