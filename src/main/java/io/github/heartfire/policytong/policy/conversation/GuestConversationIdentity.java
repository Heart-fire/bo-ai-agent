package io.github.heartfire.policytong.policy.conversation;

import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;

/** 游客按服务端会话隔离，登录用户按账号隔离；客户端编号不能跨浏览器复用记忆。 */
public final class GuestConversationIdentity {
    private GuestConversationIdentity() { }

    public static String scope(HttpServletRequest request, String conversationId) {
        var principal = request.getUserPrincipal();
        if (principal != null) {
            String owner = principal instanceof AuthPrincipal auth ? auth.id() : principal.getName();
            return "user:" + CorpusFiles.hash((owner + "\n" + conversationId)
                    .getBytes(StandardCharsets.UTF_8));
        }
        var session = request.getSession(true);
        session.setMaxInactiveInterval(30 * 60);
        return "guest:" + CorpusFiles.hash((session.getId() + "\n" + conversationId).getBytes(StandardCharsets.UTF_8));
    }
}
