package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.auth.AuthFailure;
import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.chat.PolicyChatService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/conversations")
public class ConversationController {
    public record RenameRequest(String title) { }

    private final PolicyChatService chatService;

    public ConversationController(PolicyChatService chatService) { this.chatService = chatService; }

    @GetMapping
    public List<PolicyChatRepositoryView.Summary> list(HttpServletRequest request) {
        return chatService.listConversations(userId(request)).stream().map(PolicyChatRepositoryView.Summary::of).toList();
    }

    @GetMapping("/{id}")
    public PolicyChatRepositoryView.Detail get(@PathVariable String id, HttpServletRequest request) {
        return PolicyChatRepositoryView.Detail.of(chatService.getConversation(userId(request), id));
    }

    @PatchMapping("/{id}")
    public PolicyChatRepositoryView.Summary rename(@PathVariable String id, @RequestBody RenameRequest body,
                                                   HttpServletRequest request) {
        return PolicyChatRepositoryView.Summary.of(chatService.renameConversation(userId(request), id, body == null ? null : body.title()));
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, HttpServletRequest request) {
        chatService.deleteConversation(userId(request), id);
        return Map.of("deleted", true);
    }

    private static UUID userId(HttpServletRequest request) {
        if (request.getUserPrincipal() instanceof AuthPrincipal auth) {
            try { return UUID.fromString(auth.id()); } catch (IllegalArgumentException ignored) { }
        }
        throw new AuthFailure(401, "LOGIN_REQUIRED", "请先登录");
    }

    @ModelAttribute
    public void noCache(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<?> failure(AuthFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.code(), "message", failure.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST", "message", exception.getMessage()));
    }
}
