package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.auth.AuthFailure;
import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.chat.PolicyChatRepository;
import io.github.heartfire.policytong.policy.chat.PolicyChatService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/feedback")
public class FeedbackController {
    public record FeedbackRequest(UUID messageId, Integer rating, String comment) { }

    private final PolicyChatService chatService;

    public FeedbackController(PolicyChatService chatService) { this.chatService = chatService; }

    @GetMapping
    public List<PolicyChatRepository.FeedbackView> list(HttpServletRequest request) {
        return chatService.listFeedback(userId(request));
    }

    @PostMapping
    public PolicyChatRepository.FeedbackView submit(@RequestBody FeedbackRequest body, HttpServletRequest request) {
        if (body == null) throw new AuthFailure(400, "INVALID_REQUEST", "缺少反馈内容");
        return chatService.submitFeedback(userId(request), body.messageId(), body.rating(), body.comment());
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
