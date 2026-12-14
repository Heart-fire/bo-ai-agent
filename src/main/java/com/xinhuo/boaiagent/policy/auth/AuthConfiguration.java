package com.xinhuo.boaiagent.policy.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class AuthConfiguration {
    @Bean AuthStore authStore(DataSource dataSource) {
        return new PolicyAuthRepository(dataSource::getConnection);
    }

    @Bean PasswordHasher passwordHasher() { return new PasswordHasher(); }

    @Bean AuthService authService(AuthStore store, PasswordHasher hasher) {
        return new AuthService(store, hasher);
    }

    @Bean AuthSessionFilter authSessionFilter() { return new AuthSessionFilter(); }
}
