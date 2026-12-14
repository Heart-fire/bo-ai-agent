package com.xinhuo.boaiagent.policy.auth;

import com.xinhuo.boaiagent.config.PolicyFeatureAccessConfig;
import com.xinhuo.boaiagent.controller.AuthController;
import com.xinhuo.boaiagent.policy.conversation.GuestConversationIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AuthTest {
    static final class MemoryStore implements AuthStore {
        final Map<String, AuthUser> users = new HashMap<>();
        @Override public Optional<AuthUser> findByUsername(String usernameNorm) { return Optional.ofNullable(users.get(usernameNorm)); }
        @Override public Optional<AuthUser> findById(UUID id) { return users.values().stream().filter(u -> u.id().equals(id)).findFirst(); }
        @Override public void insert(AuthUser user) {
            if (users.putIfAbsent(user.username().toLowerCase(), user) != null) throw new AuthFailure(409, "USERNAME_TAKEN", "用户名已被注册");
        }
    }

    @Test void passwordHashUsesSaltAndRejectsWrongPassword() {
        var hasher = new PasswordHasher();
        String first = hasher.hash("secret123");
        String second = hasher.hash("secret123");
        assertNotEquals(first, second);
        assertTrue(hasher.matches("secret123", first));
        assertFalse(hasher.matches("wrong123", first));
        assertFalse(hasher.matches("secret123", "not-a-hash"));
        assertFalse(hasher.matches("secret123", "pbkdf2$10000$bad$bad"));
    }

    @Test void registerLoginAndDuplicateUsername() {
        var service = new AuthService(new MemoryStore(), new PasswordHasher());
        var registered = service.register("Policy_User", "secret123");
        assertEquals("Policy_User", registered.username());
        assertEquals(registered.id(), service.login("policy_user", "secret123").id());
        var conflict = assertThrows(AuthFailure.class, () -> service.register("POLICY_USER", "secret123"));
        assertEquals(409, conflict.status());
        var bad = assertThrows(AuthFailure.class, () -> service.login("policy_user", "wrong123"));
        assertEquals(401, bad.status());
        var missing = assertThrows(AuthFailure.class, () -> service.login("nobody", "secret123"));
        assertEquals(401, missing.status());
        assertEquals("BAD_CREDENTIALS", missing.code());
        assertEquals(400, assertThrows(AuthFailure.class, () -> service.register("ab", "secret123")).status());
        assertEquals(400, assertThrows(AuthFailure.class, () -> service.register("valid_name", "123")).status());
    }

    @Test void loginExposesPrincipalAndUnlocksProtectedResearch() throws Exception {
        var service = new AuthService(new MemoryStore(), new PasswordHasher());
        var controller = new AuthController(service);
        service.register("tester", "secret123");

        var request = new MockHttpServletRequest();
        assertFalse(controller.me(request).authenticated());
        assertEquals(401, rejectedByResearchGate(request));

        var sessionView = controller.login(new AuthController.Credentials("tester", "secret123"), request);
        assertTrue(sessionView.authenticated());
        assertEquals("tester", sessionView.username());
        assertNotNull(request.getSession(false).getAttribute(AuthPrincipal.SESSION_KEY));

        // 模拟后续请求携带同一会话，经过过滤器后应看到 Principal 并可访问深度分析。
        var next = new MockHttpServletRequest();
        next.setSession((MockHttpSession) request.getSession(false));
        var chain = new MockFilterChain();
        new AuthSessionFilter().doFilter(next, new MockHttpServletResponse(), chain);
        var authenticated = (jakarta.servlet.http.HttpServletRequest) chain.getRequest();
        assertNotNull(authenticated.getUserPrincipal());
        assertEquals("tester", authenticated.getUserPrincipal().getName());
        assertTrue(controller.me(authenticated).authenticated());
        var gateResponse = new MockHttpServletResponse();
        assertTrue(new PolicyFeatureAccessConfig.LoginRequired().preHandle(authenticated, gateResponse, new Object()));

        controller.logout(authenticated);
        assertNull(authenticated.getSession(false));
        var afterLogout = new MockHttpServletRequest();
        var logoutChain = new MockFilterChain();
        new AuthSessionFilter().doFilter(afterLogout, new MockHttpServletResponse(), logoutChain);
        var anonymousAgain = (jakarta.servlet.http.HttpServletRequest) logoutChain.getRequest();
        assertNull(anonymousAgain.getUserPrincipal());
        assertFalse(controller.me(anonymousAgain).authenticated());
    }

    @Test void loggedInUsersGetIsolatedConversationScopes() {
        var first = new MockHttpServletRequest();
        first.setUserPrincipal(new AuthPrincipal("id-1", "alice"));
        var second = new MockHttpServletRequest();
        second.setUserPrincipal(new AuthPrincipal("id-2", "alice"));
        String firstScope = GuestConversationIdentity.scope(first, "same-conversation");
        String secondScope = GuestConversationIdentity.scope(second, "same-conversation");
        assertTrue(firstScope.startsWith("user:"));
        assertNotEquals(firstScope, secondScope);
        assertEquals(firstScope, GuestConversationIdentity.scope(first, "same-conversation"));

        var guest = new MockHttpServletRequest();
        String guestScope = GuestConversationIdentity.scope(guest, "same-conversation");
        assertTrue(guestScope.startsWith("guest:"));
        assertNotEquals(firstScope, guestScope);
        assertNotEquals(guestScope, GuestConversationIdentity.scope(new MockHttpServletRequest(), "same-conversation"));
    }

    private static int rejectedByResearchGate(MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        var interceptor = new PolicyFeatureAccessConfig.LoginRequired();
        assertFalse(interceptor.preHandle(request, response, new Object()));
        return response.getStatus();
    }
}
