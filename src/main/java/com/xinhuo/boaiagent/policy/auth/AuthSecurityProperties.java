package com.xinhuo.boaiagent.policy.auth;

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
}
