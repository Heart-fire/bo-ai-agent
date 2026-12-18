package io.github.heartfire.policytong.policy.auth;

import java.util.UUID;

public record AuthUser(UUID id, String username, String passwordHash, String displayName, String gender,
                       String avatarKey, String role, String createdAt) {
    public AuthUser(UUID id, String username, String passwordHash) {
        this(id, username, passwordHash, null, "UNKNOWN", null, "USER", null);
    }
}
