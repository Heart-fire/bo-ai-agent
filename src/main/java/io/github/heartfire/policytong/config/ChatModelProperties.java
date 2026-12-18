package io.github.heartfire.policytong.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/** 前端可选择的聊天模型清单（按厂商分组），由 application.yml 配置。 */
@Data
@ConfigurationProperties(prefix = "policy.chat-models")
public class ChatModelProperties {
    private String defaultModel;
    private List<Provider> providers = new ArrayList<>();

    @Data
    public static class Provider {
        private String id;
        private String label;
        /** 对应 ModelRouteConfig.modelRoute 的路由键，如 dashscope / deepseek */
        private String route;
        private List<Model> models = new ArrayList<>();
    }

    @Data
    public static class Model {
        private String id;
        private String label;
        private String description;
    }
}
