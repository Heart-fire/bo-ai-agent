package com.xinhuo.boaiagent.controller;

import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import com.xinhuo.boaiagent.policy.auth.AuthPrincipal;
import com.xinhuo.boaiagent.policy.chat.PolicyChatRepository;
import com.xinhuo.boaiagent.policy.chat.PolicyChatService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/favorites")
public class FavoriteController {
    public record FavoriteRequest(UUID messageId) { }

    private final PolicyChatService chatService;

    public FavoriteController(PolicyChatService chatService) { this.chatService = chatService; }

    @GetMapping
    public List<PolicyChatRepository.FavoriteView> list(HttpServletRequest request) {
        return chatService.listFavorites(userId(request));
    }

    @PostMapping
    public PolicyChatRepository.FavoriteView add(@RequestBody FavoriteRequest body, HttpServletRequest request) {
        return chatService.addFavorite(userId(request), body == null ? null : body.messageId());
    }

    @DeleteMapping("/{messageId}")
    public Map<String, Object> remove(@PathVariable UUID messageId, HttpServletRequest request) {
        return Map.of("removed", chatService.removeFavorite(userId(request), messageId));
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
