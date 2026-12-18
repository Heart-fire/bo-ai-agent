package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.auth.AuthFailure;
import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.chat.PolicyChatRepository;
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
    public record CreateRequest(String conversationId, List<UUID> messageIds, String title) { }
    public record RenameRequest(String title) { }
    public record BatchDeleteRequest(List<UUID> ids) { }

    private final PolicyChatService chatService;

    public FavoriteController(PolicyChatService chatService) { this.chatService = chatService; }

    @GetMapping
    public List<PolicyChatRepository.FavoriteSummary> list(HttpServletRequest request) {
        return chatService.listFavorites(userId(request));
    }

    @GetMapping("/{id}")
    public PolicyChatRepository.FavoriteDetail get(@PathVariable UUID id, HttpServletRequest request) {
        return chatService.getFavorite(userId(request), id);
    }

    @PostMapping
    public PolicyChatRepository.FavoriteDetail create(@RequestBody CreateRequest body, HttpServletRequest request) {
        if (body == null) throw new AuthFailure(400, "INVALID_REQUEST", "缺少收藏内容");
        return chatService.createFavorite(userId(request), body.conversationId(), body.title(), body.messageIds());
    }

    @PatchMapping("/{id}")
    public PolicyChatRepository.FavoriteSummary rename(@PathVariable UUID id, @RequestBody RenameRequest body,
                                                       HttpServletRequest request) {
        return chatService.renameFavorite(userId(request), id, body == null ? null : body.title());
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable UUID id, HttpServletRequest request) {
        return Map.of("deleted", chatService.deleteFavorites(userId(request), List.of(id)) > 0);
    }

    @PostMapping("/batch-delete")
    public Map<String, Object> batchDelete(@RequestBody BatchDeleteRequest body, HttpServletRequest request) {
        int deleted = chatService.deleteFavorites(userId(request), body == null ? List.of() : body.ids());
        return Map.of("deleted", deleted);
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
