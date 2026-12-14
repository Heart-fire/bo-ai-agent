package com.xinhuo.boaiagent.controller;

import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import com.xinhuo.boaiagent.policy.auth.AuthPrincipal;
import com.xinhuo.boaiagent.policy.auth.AuthService;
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

@RestController
@RequestMapping("/ai/auth")
public class AuthController {
    private static final int SESSION_SECONDS = 7 * 24 * 60 * 60;

    public record Credentials(String username, String password) { }

    public record SessionView(boolean authenticated, String id, String username) {
        static SessionView anonymous() { return new SessionView(false, null, null); }
        static SessionView of(AuthService.PublicUser user) {
            return new SessionView(true, user.id().toString(), user.username());
        }
    }

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/me")
    public SessionView me(HttpServletRequest request) {
        Principal principal = request.getUserPrincipal();
        if (principal instanceof AuthPrincipal auth) {
            return new SessionView(true, auth.id(), auth.username());
        }
        return SessionView.anonymous();
    }

    @PostMapping("/register")
    public SessionView register(@RequestBody Credentials credentials, HttpServletRequest request) {
        requireCredentials(credentials);
        var user = authService.register(credentials.username(), credentials.password());
        signIn(request, user);
        return SessionView.of(user);
    }

    @PostMapping("/login")
    public SessionView login(@RequestBody Credentials credentials, HttpServletRequest request) {
        requireCredentials(credentials);
        var user = authService.login(credentials.username(), credentials.password());
        signIn(request, user);
        return SessionView.of(user);
    }

    @PostMapping("/logout")
    public SessionView logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        return SessionView.anonymous();
    }

    private static void requireCredentials(Credentials credentials) {
        if (credentials == null) throw new AuthFailure(400, "INVALID_REQUEST", "请输入用户名和密码");
    }

    private static void signIn(HttpServletRequest request, AuthService.PublicUser user) {
        var session = request.getSession(true);
        // 防会话固定：登录成功后更换会话编号。
        request.changeSessionId();
        session.setAttribute(AuthPrincipal.SESSION_KEY, new AuthPrincipal(user.id().toString(), user.username()));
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
