package com.xinhuo.boaiagent.policy.conversation;

import com.xinhuo.boaiagent.policy.document.CorpusFiles;
import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;

/** 使用服务端会话归属，客户端编号不能跨浏览器复用记忆。 */
public final class GuestConversationIdentity {
    private GuestConversationIdentity() { }

    public static String scope(HttpServletRequest request, String conversationId) {
        var session = request.getSession(true);
        session.setMaxInactiveInterval(30 * 60);
        return "guest:" + CorpusFiles.hash((session.getId() + "\n" + conversationId).getBytes(StandardCharsets.UTF_8));
    }
}
