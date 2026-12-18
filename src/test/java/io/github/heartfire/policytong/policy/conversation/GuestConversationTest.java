package io.github.heartfire.policytong.policy.conversation;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class GuestConversationTest {
    @Test void equalClientIdsCannotReadAnotherBrowsersMemory() {
        var first = new MockHttpServletRequest();
        var second = new MockHttpServletRequest();
        String firstId = GuestConversationIdentity.scope(first, "same-client-id");
        String secondId = GuestConversationIdentity.scope(second, "same-client-id");
        assertNotEquals(firstId, secondId);
        var memory = new GuestChatMemory();
        memory.add(firstId, new UserMessage("仅浏览器甲可见"));
        assertTrue(memory.get(secondId).isEmpty());
        var followup = new MockHttpServletRequest();
        followup.setSession((MockHttpSession) first.getSession());
        assertEquals(firstId, GuestConversationIdentity.scope(followup, "same-client-id"));
        assertEquals("仅浏览器甲可见", memory.get(firstId).getFirst().getText());
        assertNotEquals(firstId, GuestConversationIdentity.scope(first, "new-conversation"));
    }

    @Test void expiredMemoryIsUnavailableAndCapacityIsBounded() {
        var clock = new AdjustableClock();
        var memory = new GuestChatMemory(clock, Duration.ofMinutes(30), 2);
        memory.add("first", new UserMessage("临时内容"));
        clock.now = clock.now.plusSeconds(1801);
        assertTrue(memory.get("first").isEmpty());
        memory.add("a", new UserMessage("a"));
        memory.add("b", new UserMessage("b"));
        memory.add("c", new UserMessage("c"));
        assertTrue(memory.get("a").isEmpty());
        assertFalse(memory.get("b").isEmpty());
        memory.clear("b");
        assertTrue(memory.get("b").isEmpty());
    }

    @Test void accountFeaturesRejectAnonymousRequestsBeforeRunningHandlers() throws Exception {
        var interceptor = new io.github.heartfire.policytong.config.PolicyFeatureAccessConfig.LoginRequired();
        var request = new MockHttpServletRequest();
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("LOGIN_REQUIRED"));
        request.setUserPrincipal(() -> "test-account");
        assertTrue(interceptor.preHandle(request, new org.springframework.mock.web.MockHttpServletResponse(), new Object()));
    }

    private static final class AdjustableClock extends Clock {
        Instant now = Instant.parse("2026-12-14T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
