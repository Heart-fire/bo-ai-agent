package io.github.heartfire.policytong.policy.auth;

import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.ingestion.IngestTaskRepository.Connections;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL 账号存储；首次使用时建表/迁移，避免游客功能依赖数据库初始化。 */
public final class PolicyAuthRepository implements AuthStore {
    private final Connections connections;
    private volatile boolean schemaReady;

    public PolicyAuthRepository(Connections connections) { this.connections = connections; }

    private void ensureSchema() {
        if (schemaReady) return;
        synchronized (this) {
            if (schemaReady) return;
            try { initializeSchema(); schemaReady = true; }
            catch (SQLException | IOException e) {
                throw new AuthFailure(503, "AUTH_UNAVAILABLE", "账号服务暂时不可用，请稍后再试");
            }
        }
    }

    public void initializeSchema() throws SQLException, IOException {
        applyMigration(1, "/db/policy-auth/V001__create_auth.sql");
        applyMigration(2, "/db/policy-auth/V002__create_auth_events.sql");
        applyMigration(3, "/db/policy-auth/V003__profile_and_role.sql");
    }

    private void applyMigration(int version, String resource) throws SQLException, IOException {
        String script;
        try (var input = getClass().getResourceAsStream(resource)) {
            if (input == null) throw new IOException("未找到账号表迁移脚本：" + resource);
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        String checksum = CorpusFiles.hash(script.getBytes(StandardCharsets.UTF_8));
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, "SELECT pg_advisory_xact_lock(71420261141)");
                execute(connection, "CREATE SCHEMA IF NOT EXISTS policy_auth");
                execute(connection, """
                        CREATE TABLE IF NOT EXISTS policy_auth.schema_migration
                        (version INTEGER PRIMARY KEY, checksum CHAR(64) NOT NULL,
                         applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp())
                        """);
                try (var statement = connection.prepareStatement(
                        "SELECT checksum FROM policy_auth.schema_migration WHERE version=?")) {
                    statement.setInt(1, version);
                    try (var result = statement.executeQuery()) {
                        if (result.next()) {
                            if (!checksum.equals(result.getString(1)))
                                throw new IllegalStateException("已执行脚本不可修改，请新增迁移");
                            connection.commit();
                            return;
                        }
                    }
                }
                execute(connection, script);
                try (var statement = connection.prepareStatement(
                        "INSERT INTO policy_auth.schema_migration(version,checksum) VALUES(?,?)")) {
                    statement.setInt(1, version);
                    statement.setString(2, checksum);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    @Override
    public Optional<AuthUser> findByUsername(String usernameNorm) {
        ensureSchema();
        return queryOne("SELECT " + COLUMNS + " FROM policy_auth.t_user WHERE username_norm=?", usernameNorm);
    }

    @Override
    public Optional<AuthUser> findById(UUID id) {
        ensureSchema();
        return queryOne("SELECT " + COLUMNS + " FROM policy_auth.t_user WHERE id=?", id);
    }

    @Override
    public void insert(AuthUser user) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("""
                     INSERT INTO policy_auth.t_user(id,username,username_norm,password_hash,display_name,gender,avatar_key,role,created_at)
                     VALUES(?,?,?,?,?,?,?,?,clock_timestamp())
                     """)) {
            statement.setObject(1, user.id());
            statement.setString(2, user.username());
            statement.setString(3, user.username().toLowerCase(Locale.ROOT));
            statement.setString(4, user.passwordHash());
            statement.setString(5, user.displayName());
            statement.setString(6, user.gender() == null ? "UNKNOWN" : user.gender());
            statement.setString(7, user.avatarKey());
            statement.setString(8, user.role() == null ? "USER" : user.role());
            statement.executeUpdate();
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState()))
                throw new AuthFailure(409, "USERNAME_TAKEN", "用户名已被注册");
            throw new AuthFailure(503, "AUTH_UNAVAILABLE", "账号服务暂时不可用，请稍后再试");
        }
    }

    @Override
    public void updateProfile(UUID id, String displayName, String gender) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "UPDATE policy_auth.t_user SET display_name=?, gender=?, updated_at=clock_timestamp() WHERE id=?")) {
            statement.setString(1, displayName);
            statement.setString(2, gender);
            statement.setObject(3, id);
            if (statement.executeUpdate() == 0) throw new AuthFailure(404, "NOT_FOUND", "账号不存在");
        } catch (SQLException e) { throw authUnavailable(); }
    }

    @Override
    public void updateAvatar(UUID id, String avatarKey) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "UPDATE policy_auth.t_user SET avatar_key=?, updated_at=clock_timestamp() WHERE id=?")) {
            statement.setString(1, avatarKey);
            statement.setObject(2, id);
            if (statement.executeUpdate() == 0) throw new AuthFailure(404, "NOT_FOUND", "账号不存在");
        } catch (SQLException e) { throw authUnavailable(); }
    }

    @Override
    public void updatePassword(UUID id, String passwordHash) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "UPDATE policy_auth.t_user SET password_hash=?, updated_at=clock_timestamp() WHERE id=?")) {
            statement.setString(1, passwordHash);
            statement.setObject(2, id);
            if (statement.executeUpdate() == 0) throw new AuthFailure(404, "NOT_FOUND", "账号不存在");
        } catch (SQLException e) { throw authUnavailable(); }
    }

    @Override
    public void updateRole(UUID id, String role) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "UPDATE policy_auth.t_user SET role=?, updated_at=clock_timestamp() WHERE id=?")) {
            statement.setString(1, role);
            statement.setObject(2, id);
            if (statement.executeUpdate() == 0) throw new AuthFailure(404, "NOT_FOUND", "账号不存在");
        } catch (SQLException e) { throw authUnavailable(); }
    }

    @Override
    public void recordEvent(AuthEvent event) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "INSERT INTO policy_auth.t_auth_event(event_type,user_id,username,ip,detail) VALUES(?,?,?,?,?)")) {
            statement.setString(1, event.eventType());
            statement.setObject(2, event.userId());
            statement.setString(3, event.username());
            statement.setString(4, event.ip() == null ? "unknown" : event.ip());
            statement.setString(5, event.detail());
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("认证审计写入失败", e);
        }
    }

    private static final String COLUMNS =
            "id,username,password_hash,display_name,gender,avatar_key,role,created_at";

    private Optional<AuthUser> queryOne(String sql, Object parameter) {
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, parameter);
            try (var result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                return Optional.of(map(result));
            }
        } catch (SQLException e) { throw authUnavailable(); }
    }

    private static AuthUser map(ResultSet result) throws SQLException {
        java.sql.Timestamp created = result.getTimestamp("created_at");
        return new AuthUser(
                result.getObject("id", UUID.class),
                result.getString("username"),
                result.getString("password_hash"),
                result.getString("display_name"),
                result.getString("gender"),
                result.getString("avatar_key"),
                result.getString("role"),
                created == null ? null : created.toInstant().toString());
    }

    private static AuthFailure authUnavailable() {
        return new AuthFailure(503, "AUTH_UNAVAILABLE", "账号服务暂时不可用，请稍后再试");
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }
}
