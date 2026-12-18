package io.github.heartfire.policytong.policy.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 账号安全策略：注册开关、登录失败限流、注册频率限制。 */
@Data
@ConfigurationProperties(prefix = "policy.auth")
public class AuthSecurityProperties {
    private boolean registerEnabled = true;
    private int loginMaxFailures = 5;
    private int lockMinutes = 15;
    private int registerMaxPerHour = 10;
    /** 注册时授予管理员角色的用户名白名单（逗号分隔，默认空） */
    private String adminUsernames = "";
    /** 启动时确保存在的默认管理员账号（仅通过本地配置/环境变量提供，不写入仓库与文档） */
    private String defaultAdminUsername = "";
    private String defaultAdminPassword = "";

    public java.util.Set<String> adminUsernameSet() {
        if (adminUsernames == null || adminUsernames.isBlank()) return java.util.Set.of();
        return java.util.Arrays.stream(adminUsernames.split(","))
                .map(String::trim).filter(s -> !s.isBlank())
                .map(s -> s.toLowerCase(java.util.Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
    }
}
