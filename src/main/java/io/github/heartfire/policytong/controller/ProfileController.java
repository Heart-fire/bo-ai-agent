package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.auth.AuthFailure;
import io.github.heartfire.policytong.policy.auth.AuthPrincipal;
import io.github.heartfire.policytong.policy.auth.AuthService;
import io.github.heartfire.policytong.policy.document.ObjectStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/profile")
public class ProfileController {
    public record UpdateRequest(String displayName, String gender) { }
    public record PasswordRequest(String currentPassword, String newPassword) { }
    public record ProfileView(String id, String username, String displayName, String gender,
                              String avatarUrl, String role, String createdAt) {
        static ProfileView of(AuthService.PublicUser user) {
            String displayName = user.displayName() == null || user.displayName().isBlank()
                    ? user.username() : user.displayName();
            String avatarUrl = user.avatarKey() == null || user.avatarKey().isBlank()
                    ? null : "/ai/profile/avatar?v=" + (user.avatarKey().hashCode() & 0xffffffffL);
            return new ProfileView(user.id().toString(), user.username(), displayName,
                    user.gender() == null ? "UNKNOWN" : user.gender(), avatarUrl,
                    user.role() == null ? "USER" : user.role(), user.createdAt());
        }
    }

    private final AuthService authService;
    private final ObjectStore avatarStore;

    public ProfileController(AuthService authService,
                             @Qualifier("avatarObjectStore") ObjectStore avatarStore) {
        this.authService = authService;
        this.avatarStore = avatarStore;
    }

    @GetMapping
    public ProfileView profile(HttpServletRequest request) {
        return loadProfile(userId(request));
    }

    @PatchMapping
    public ProfileView update(@RequestBody UpdateRequest body, HttpServletRequest request) {
        if (body == null) throw new AuthFailure(400, "INVALID_REQUEST", "缺少资料内容");
        authService.updateProfile(userId(request), body.displayName(), body.gender());
        return loadProfile(userId(request));
    }

    @PostMapping("/password")
    public Map<String, Object> changePassword(@RequestBody PasswordRequest body, HttpServletRequest request) {
        if (body == null) throw new AuthFailure(400, "INVALID_REQUEST", "缺少密码信息");
        authService.changePassword(userId(request), body.currentPassword(), body.newPassword());
        return Map.of("changed", true);
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfileView uploadAvatar(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        UUID userId = userId(request);
        if (file == null || file.isEmpty()) throw new AuthFailure(400, "INVALID_FILE", "请选择头像图片");
        if (file.getSize() > 2L * 1024 * 1024) throw new AuthFailure(400, "FILE_TOO_LARGE", "头像不能超过 2MB");
        byte[] bytes;
        try { bytes = file.getBytes(); } catch (IOException e) { throw new AuthFailure(400, "INVALID_FILE", "头像读取失败"); }
        String type = detectImageType(bytes);
        if (type == null) throw new AuthFailure(400, "INVALID_IMAGE", "仅支持 JPG、PNG、WebP 图片");
        String ext = type.substring("image/".length()).replace("jpeg", "jpg");
        String key = "u-" + userId + "/" + UUID.randomUUID() + "." + ext;
        String oldKey = authService.rawUser(userId).map(u -> u.avatarKey()).orElse(null);
        try {
            avatarStore.put(key, bytes, type);
        } catch (IOException e) {
            throw new AuthFailure(503, "STORAGE_UNAVAILABLE", "头像存储暂时不可用，请稍后再试");
        }
        authService.updateAvatar(userId, key);
        if (oldKey != null && !oldKey.equals(key)) {
            try { avatarStore.delete(oldKey); } catch (IOException ignored) { }
        }
        return loadProfile(userId);
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar(HttpServletRequest request) {
        UUID userId = userId(request);
        String key = authService.rawUser(userId).map(u -> u.avatarKey()).orElse(null);
        if (key == null || key.isBlank()) return ResponseEntity.notFound().build();
        try {
            byte[] bytes = avatarStore.get(key);
            String type = contentType(key);
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
                    .cacheControl(CacheControl.noCache().cachePrivate())
                    .header("X-Content-Type-Options", "nosniff")
                    .body(bytes);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    private ProfileView loadProfile(UUID userId) {
        return authService.findById(userId).map(ProfileView::of)
                .orElseThrow(() -> new AuthFailure(404, "NOT_FOUND", "账号不存在"));
    }

    private static UUID userId(HttpServletRequest request) {
        if (request.getUserPrincipal() instanceof AuthPrincipal auth) {
            try { return UUID.fromString(auth.id()); } catch (IllegalArgumentException ignored) { }
        }
        throw new AuthFailure(401, "LOGIN_REQUIRED", "请先登录");
    }

    private static String detectImageType(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff)
            return "image/jpeg";
        if (b.length >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 0x50 && b[2] == 0x4e && b[3] == 0x47
                && b[4] == 0x0d && b[5] == 0x0a && b[6] == 0x1a && b[7] == 0x0a)
            return "image/png";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P')
            return "image/webp";
        return null;
    }

    private static String contentType(String key) {
        String lower = key.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<?> tooLarge(MaxUploadSizeExceededException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                Map.of("code", "FILE_TOO_LARGE", "message", "头像不能超过 2MB"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST", "message", exception.getMessage()));
    }
}
