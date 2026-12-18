package io.github.heartfire.policytong.policy.preparation;

import io.github.heartfire.policytong.policy.retrieval.PolicyEvidenceService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class PreparationConfiguration {
    @Bean PreparationRepository preparationRepository(DataSource dataSource) { return new PreparationRepository(dataSource::getConnection); }
    @Bean PreparationService preparationService(PolicyEvidenceService evidence, PreparationRepository repository) {
        return new PreparationService(evidence, repository);
    }
    @Bean PreparationIdentity preparationIdentity() { return new PreparationIdentity(); }
}
