package io.github.heartfire.policytong.policy.auth;

import java.io.Serializable;
import java.security.Principal;

/** 写入 HttpSession 的已登录身份，ID 与用户名均可追溯。 */
public record AuthPrincipal(String id, String username, String role) implements Principal, Serializable {
    private static final long serialVersionUID = 1L;
    public static final String SESSION_KEY = "policy.auth.user";

    public AuthPrincipal(String id, String username) { this(id, username, "USER"); }

    @Override
    public String getName() { return username; }

    public boolean isAdmin() { return "ADMIN".equals(role); }
}
