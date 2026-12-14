package com.xinhuo.boaiagent.policy.auth;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** 账号注册与校验；不依赖 Web 层，便于单元测试。 */
public final class AuthService {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,32}");
    private static final int MIN_PASSWORD = 6;
    private static final int MAX_PASSWORD = 128;

    public record PublicUser(UUID id, String username) { }

    private final AuthStore store;
    private final PasswordHasher hasher;

    public AuthService(AuthStore store, PasswordHasher hasher) {
        this.store = store;
        this.hasher = hasher;
    }

    public PublicUser register(String username, String password) {
        String display = validateUsername(username);
        validatePassword(password);
        String normalized = normalize(display);
        if (store.findByUsername(normalized).isPresent()) {
            throw new AuthFailure(409, "USERNAME_TAKEN", "用户名已被注册");
        }
        var user = new AuthUser(UUID.randomUUID(), display, hasher.hash(password));
        try {
            store.insert(user);
        } catch (AuthFailure e) {
            throw e;
        }
        return new PublicUser(user.id(), user.username());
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
        return new PublicUser(user.get().id(), user.get().username());
    }

    public Optional<PublicUser> findById(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        try {
            return store.findById(UUID.fromString(id)).map(user -> new PublicUser(user.id(), user.username()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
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
