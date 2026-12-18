package io.github.heartfire.policytong.policy.runtime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

@Configuration
public class PolicyRuntimeConfiguration {
    @Bean
    RedisRunGate policyRunGate(StringRedisTemplate redis,
                              @Value("${policy.runtime.max-concurrent-runs:2}") int concurrency) {
        return new RedisRunGate(redis, "policy:{runtime}", concurrency, Duration.ofSeconds(60));
    }

    @Bean
    SseRunCoordinator policyRunCoordinator(RedisRunGate gate,
                                           io.github.heartfire.policytong.policy.observability.RunMetricsRecorder metrics) {
        return new SseRunCoordinator(gate, 4, metrics);
    }
}
