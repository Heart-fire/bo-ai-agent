package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.auth.AuthAuditLogger;
import io.github.heartfire.policytong.policy.auth.AuthFailure;
import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.auth.AuthSecurityProperties;
import io.github.heartfire.policytong.policy.auth.AuthService;
import io.github.heartfire.policytong.policy.auth.LoginRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/auth")
public class AuthController {
    private static final int SESSION_SECONDS = 7 * 24 * 60 * 60;

    public record Credentials(String username, String password) { }

    public record SessionView(boolean authenticated, String id, String username, String displayName,
                              String gender, String avatarUrl, String role, String createdAt) {
        static SessionView anonymous() { return new SessionView(false, null, null, null, null, null, null, null); }
        static SessionView of(AuthService.PublicUser user) {
            String displayName = user.displayName() == null || user.displayName().isBlank()
                    ? user.username() : user.displayName();
            String avatarUrl = user.avatarKey() == null || user.avatarKey().isBlank()
                    ? null : "/ai/profile/avatar?v=" + Integer.toUnsignedString(user.avatarKey().hashCode());
            return new SessionView(true, user.id().toString(), user.username(), displayName,
                    user.gender() == null ? "UNKNOWN" : user.gender(), avatarUrl,
                    user.role() == null ? "USER" : user.role(), user.createdAt());
        }
    }

    private final AuthService authService;
    private final LoginRateLimiter rateLimiter;
    private final AuthAuditLogger audit;
    private final AuthSecurityProperties security;

    public AuthController(AuthService authService, LoginRateLimiter rateLimiter,
                          AuthAuditLogger audit, AuthSecurityProperties security) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.security = security;
    }

    @GetMapping("/me")
    public SessionView me(HttpServletRequest request) {
        Principal principal = request.getUserPrincipal();
        if (principal instanceof AuthPrincipal auth) {
            return authService.findById(auth.id()).map(SessionView::of).orElse(SessionView.anonymous());
        }
        return SessionView.anonymous();
    }

    @PostMapping("/register")
    public SessionView register(@RequestBody Credentials credentials, HttpServletRequest request) {
        requireCsrf(request);
        requireCredentials(credentials);
        String ip = clientIp(request);
        if (!security.isRegisterEnabled()) {
            audit.record("REGISTER", null, credentials.username(), ip, "REGISTER_DISABLED");
            throw new AuthFailure(403, "REGISTER_DISABLED", "注册暂未开放");
        }
        rateLimiter.checkRegisterAllowed(ip);
        var user = authService.register(credentials.username(), credentials.password());
        audit.record("REGISTER", user.id(), user.username(), ip, null);
        signIn(request, user);
        return SessionView.of(user);
    }

    @PostMapping("/login")
    public SessionView login(@RequestBody Credentials credentials, HttpServletRequest request) {
        requireCsrf(request);
        requireCredentials(credentials);
        String ip = clientIp(request);
        try {
            rateLimiter.checkLoginAllowed(credentials.username(), ip);
        } catch (AuthFailure blocked) {
            audit.record("LOGIN_BLOCKED", null, credentials.username(), ip, blocked.code());
            throw blocked;
        }
        try {
            var user = authService.login(credentials.username(), credentials.password());
            rateLimiter.clearLoginFailures(credentials.username());
            audit.record("LOGIN_SUCCESS", user.id(), user.username(), ip, null);
            signIn(request, user);
            return SessionView.of(user);
        } catch (AuthFailure failed) {
            if (failed.status() == 401) rateLimiter.recordLoginFailure(credentials.username(), ip);
            audit.record("LOGIN_FAILED", null, credentials.username(), ip, failed.code());
            throw failed;
        }
    }

    @PostMapping("/logout")
    public SessionView logout(HttpServletRequest request) {
        requireCsrf(request);
        Principal principal = request.getUserPrincipal();
        UUID userId = principal instanceof AuthPrincipal auth ? parseUuid(auth.id()) : null;
        String username = principal == null ? null : principal.getName();
        audit.record("LOGOUT", userId, username, clientIp(request), null);
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        return SessionView.anonymous();
    }

    private static void requireCsrf(HttpServletRequest request) {
        if (!"1".equals(request.getHeader("X-Policy-Request"))) {
            throw new AuthFailure(403, "CSRF_CHECK_FAILED", "请求缺少确认标记");
        }
    }

    private static void requireCredentials(Credentials credentials) {
        if (credentials == null) throw new AuthFailure(400, "INVALID_REQUEST", "请输入用户名和密码");
    }

    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }

    private static UUID parseUuid(String value) {
        try { return UUID.fromString(value); } catch (RuntimeException e) { return null; }
    }

    private static void signIn(HttpServletRequest request, AuthService.PublicUser user) {
        var session = request.getSession(true);
        // 防会话固定：登录成功后更换会话编号。
        request.changeSessionId();
        session.setAttribute(AuthPrincipal.SESSION_KEY,
                new AuthPrincipal(user.id().toString(), user.username(), user.role() == null ? "USER" : user.role()));
        session.setMaxInactiveInterval(SESSION_SECONDS);
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<?> failure(AuthFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.code(), "message", failure.getMessage()));
    }
}
