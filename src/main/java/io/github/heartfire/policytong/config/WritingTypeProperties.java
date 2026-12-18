package io.github.heartfire.policytong.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/** 写作技能下的文种/场景清单，由 application.yml 配置。 */
@Data
@ConfigurationProperties(prefix = "policy.writing")
public class WritingTypeProperties {
    private List<Type> types = new ArrayList<>();

    @Data
    public static class Type {
        private String id;
        private String label;
        private String description;
    }
}
