package io.github.heartfire.policytong.policy.auth;

import java.util.UUID;

/** 认证审计事件；ip 由服务端获取，不信任客户端转发头。 */
public record AuthEvent(String eventType, UUID userId, String username, String ip, String detail) { }
