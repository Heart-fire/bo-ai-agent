package io.github.heartfire.policytong.policy.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Principal;

/** 从服务端会话恢复登录身份，供拦截器与业务代码使用 request.getUserPrincipal()。 */
public final class AuthSessionFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Object principal = session == null ? null : session.getAttribute(AuthPrincipal.SESSION_KEY);
        if (principal instanceof AuthPrincipal auth) {
            chain.doFilter(new AuthRequestWrapper(request, auth), response);
        } else {
            chain.doFilter(request, response);
        }
    }

    static final class AuthRequestWrapper extends HttpServletRequestWrapper {
        private final AuthPrincipal principal;

        AuthRequestWrapper(HttpServletRequest request, AuthPrincipal principal) {
            super(request);
            this.principal = principal;
        }

        @Override
        public Principal getUserPrincipal() { return principal; }

        @Override
        public String getRemoteUser() { return principal.getName(); }

        @Override
        public boolean isUserInRole(String role) {
            return role != null && role.equalsIgnoreCase(principal.role());
        }
    }
}
