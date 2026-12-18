package io.github.heartfire.policytong.policy.auth;

import java.util.Optional;
import java.util.UUID;

public interface AuthStore {
    Optional<AuthUser> findByUsername(String usernameNorm);

    Optional<AuthUser> findById(UUID id);

    void insert(AuthUser user);

    default void recordEvent(AuthEvent event) { }

    default void updateProfile(UUID id, String displayName, String gender) { }

    default void updateAvatar(UUID id, String avatarKey) { }

    default void updatePassword(UUID id, String passwordHash) { }

    default void updateRole(UUID id, String role) { }
}
