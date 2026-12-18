package io.github.heartfire.policytong.policy.auth;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** 账号注册、登录、资料与密码校验；不依赖 Web 层，便于单元测试。 */
public final class AuthService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,32}");
    private static final int MIN_PASSWORD = 6;
    private static final int MAX_PASSWORD = 128;

    public record PublicUser(UUID id, String username, String displayName, String gender,
                             String avatarKey, String role, String createdAt) {
        public PublicUser(UUID id, String username) {
            this(id, username, null, "UNKNOWN", null, "USER", null);
        }
    }

    private final AuthStore store;
    private final PasswordHasher hasher;
    private final Set<String> adminUsernames;

    public AuthService(AuthStore store, PasswordHasher hasher) { this(store, hasher, Set.of()); }

    public AuthService(AuthStore store, PasswordHasher hasher, Set<String> adminUsernames) {
        this.store = store;
        this.hasher = hasher;
        this.adminUsernames = adminUsernames == null ? Set.of() : Set.copyOf(adminUsernames);
    }

    public PublicUser register(String username, String password) {
        String display = validateUsername(username);
        validatePassword(password);
        String normalized = normalize(display);
        if (store.findByUsername(normalized).isPresent()) {
            throw new AuthFailure(409, "USERNAME_TAKEN", "用户名已被注册");
        }
        String role = adminUsernames.contains(normalized) ? "ADMIN" : "USER";
        var user = new AuthUser(UUID.randomUUID(), display, hasher.hash(password), null, "UNKNOWN", null, role, java.time.Instant.now().toString());
        store.insert(user);
        return toPublic(user);
    }

    /**
     * 确保默认管理员账号存在且角色为 ADMIN、密码与配置一致。
     * 仅由启动引导调用（账号与密码由本地配置提供，不写入仓库/文档）；不经过注册密码长度校验。
     */
    public PublicUser ensureDefaultAdmin(String username, String password) {
        String display = validateUsername(username);
        if (password == null || password.isBlank()) {
            throw new AuthFailure(400, "INVALID_PASSWORD", "默认管理员密码不能为空");
        }
        String normalized = normalize(display);
        var existing = store.findByUsername(normalized);
        if (existing.isEmpty()) {
            var user = new AuthUser(UUID.randomUUID(), display, hasher.hash(password), "管理员",
                    "UNKNOWN", null, "ADMIN", java.time.Instant.now().toString());
            store.insert(user);
            return toPublic(user);
        }
        var user = existing.get();
        boolean changed = false;
        String hash = user.passwordHash();
        String role = user.role();
        if (!"ADMIN".equals(role)) {
            store.updateRole(user.id(), "ADMIN");
            role = "ADMIN";
            changed = true;
        }
        if (!hasher.matches(password, hash)) {
            hash = hasher.hash(password);
            store.updatePassword(user.id(), hash);
            changed = true;
        }
        if (!changed) {
            return toPublic(user);
        }
        return toPublic(new AuthUser(user.id(), user.username(), hash, user.displayName(), user.gender(),
                user.avatarKey(), role, user.createdAt()));
    }

    public PublicUser login(String username, String password) {
        if (username == null || password == null || username.isBlank() || password.isEmpty()) {
            throw new AuthFailure(400, "INVALID_REQUEST", "请输入用户名和密码");
        }
        String normalized = normalize(username);
        var user = store.findByUsername(normalized);
        if (user.isEmpty() || !hasher.matches(password, user.get().passwordHash())) {
            throw new AuthFailure(401, "BAD_CREDENTIALS", "用户名或密码错误");
        }
        return toPublic(user.get());
    }

    public Optional<PublicUser> findById(String id) {
        return findById(userId(id));
    }

    public Optional<PublicUser> findById(UUID id) {
        if (id == null) return Optional.empty();
        return store.findById(id).map(this::toPublic);
    }

    public PublicUser updateProfile(UUID id, String displayName, String gender) {
        String cleanName = displayName == null ? "" : displayName.trim();
        if (cleanName.isEmpty() || cleanName.length() > 20)
            throw new AuthFailure(400, "INVALID_DISPLAY_NAME", "名称需为 1-20 个字符");
        String cleanGender = gender == null ? "UNKNOWN" : gender.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("UNKNOWN", "MALE", "FEMALE").contains(cleanGender))
            throw new AuthFailure(400, "INVALID_GENDER", "性别取值无效");
        var user = store.findById(id).orElseThrow(() -> new AuthFailure(404, "NOT_FOUND", "账号不存在"));
        store.updateProfile(id, cleanName, cleanGender);
        return toPublic(new AuthUser(user.id(), user.username(), user.passwordHash(), cleanName,
                cleanGender, user.avatarKey(), user.role(), user.createdAt()));
    }

    public PublicUser updateAvatar(UUID id, String avatarKey) {
        store.updateAvatar(id, avatarKey);
        return store.findById(id).map(this::toPublic)
                .orElseThrow(() -> new AuthFailure(404, "NOT_FOUND", "账号不存在"));
    }

    public void changePassword(UUID id, String currentPassword, String newPassword) {
        var user = store.findById(id).orElseThrow(() -> new AuthFailure(404, "NOT_FOUND", "账号不存在"));
        if (currentPassword == null || !hasher.matches(currentPassword, user.passwordHash()))
            throw new AuthFailure(400, "WRONG_PASSWORD", "当前密码不正确");
        validatePassword(newPassword);
        if (hasher.matches(newPassword, user.passwordHash()))
            throw new AuthFailure(400, "SAME_PASSWORD", "新密码不能与当前密码相同");
        store.updatePassword(id, hasher.hash(newPassword));
    }

    public Optional<AuthUser> rawUser(UUID id) {
        return id == null ? Optional.empty() : store.findById(id);
    }

    private PublicUser toPublic(AuthUser user) {
        return new PublicUser(user.id(), user.username(), user.displayName(), user.gender(),
                user.avatarKey(), user.role(), user.createdAt());
    }

    private static UUID userId(String id) {
        if (id == null || id.isBlank()) return null;
        try { return UUID.fromString(id); } catch (IllegalArgumentException e) { return null; }
    }

    private static String validateUsername(String username) {
        String value = username == null ? "" : username.trim();
        if (!USERNAME.matcher(value).matches()) {
            throw new AuthFailure(400, "INVALID_USERNAME", "用户名需为 3-32 位字母、数字或下划线");
        }
        return value;
    }

    private static void validatePassword(String password) {
        int length = password == null ? 0 : password.length();
        if (length < MIN_PASSWORD || length > MAX_PASSWORD) {
            throw new AuthFailure(400, "INVALID_PASSWORD", "密码长度需为 6-128 位");
        }
    }

    private static String normalize(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
