package com.xinhuo.boaiagent.policy.ingestion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** 数据库保存任务；文件处理不占用事务。 */
public final class IngestTaskRepository {
    @FunctionalInterface
    public interface Connections {
        Connection open() throws SQLException;
    }

    private final Connections connections;

    public IngestTaskRepository(Connections connections) {
        this.connections = connections;
    }

    /** 显式建表并核对迁移版本，不随应用自动执行。 */
    public void initializeSchema() throws SQLException, IOException {
        String script;
        try (var input = getClass().getResourceAsStream("/db/policy-ingestion/V001__create_ingest_task.sql")) {
            if (input == null) {
                throw new IOException("未找到任务表迁移文件");
            }
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        String checksum = sha256(script);
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.createStatement()) {
                    statement.execute("SELECT pg_advisory_xact_lock(71420261129)");
                    statement.execute("CREATE SCHEMA IF NOT EXISTS policy_ingestion");
                    statement.execute("""
                            CREATE TABLE IF NOT EXISTS policy_ingestion.schema_migration (
                              version INTEGER PRIMARY KEY,
                              checksum CHAR(64) NOT NULL,
                              applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
                            )
                            """);
                }
                try (var statement = connection.prepareStatement(
                        "SELECT checksum FROM policy_ingestion.schema_migration WHERE version = 1")) {
                    try (var result = statement.executeQuery()) {
                        if (result.next()) {
                            if (!checksum.equals(result.getString(1))) {
                                throw new IllegalStateException("首版迁移内容已变化，请新增迁移版本");
                            }
                            connection.commit();
                            return;
                        }
                    }
                }
                try (var statement = connection.createStatement()) {
                    statement.execute(script);
                }
                try (var statement = connection.prepareStatement(
                        "INSERT INTO policy_ingestion.schema_migration (version, checksum) VALUES (1, ?)")) {
                    statement.setString(1, checksum);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    public IngestTask submit(String operationKey, String payload, int maxAttempts) throws SQLException {
        if (operationKey == null || operationKey.isBlank() || operationKey.length() > 200
                || maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("操作键需为非空文本且不超过 200 字符，尝试次数为 1 至 10 次");
        }
        String hash = sha256(payload);
        try (Connection connection = connections.open()) {
            try (var statement = connection.prepareStatement("""
                    INSERT INTO policy_ingestion.t_policy_ingest_task
                      (id, task_type, operation_key, payload, payload_hash, max_attempts)
                    VALUES (?, 'VALIDATE_MANIFEST', ?, ?::jsonb, ?, ?)
                    ON CONFLICT (task_type, operation_key) DO NOTHING
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setString(2, operationKey);
                statement.setString(3, payload);
                statement.setString(4, hash);
                statement.setInt(5, maxAttempts);
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("""
                    SELECT * FROM policy_ingestion.t_policy_ingest_task
                    WHERE task_type = 'VALIDATE_MANIFEST' AND operation_key = ?
                    """)) {
                statement.setString(1, operationKey);
                try (var result = statement.executeQuery()) {
                    if (!result.next()) {
                        throw new IllegalStateException("提交后未找到任务记录");
                    }
                    if (!hash.equals(result.getString("payload_hash")) || maxAttempts != result.getInt("max_attempts")) {
                        throw new IllegalArgumentException("操作键已用于其他输入或重试策略");
                    }
                    return map(result);
                }
            }
        }
    }

    public Optional<IngestTask> find(UUID id) throws SQLException {
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("SELECT * FROM policy_ingestion.t_policy_ingest_task WHERE id = ?")) {
            statement.setObject(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        }
    }

    public Optional<IngestTask> claim(Duration lease) throws SQLException {
        long leaseMillis = positiveMillis(lease);
        UUID token = UUID.randomUUID();
        try (Connection connection = connections.open()) {
            // 最后一次尝试中断后，也要收敛为失败。
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        UPDATE policy_ingestion.t_policy_ingest_task
                        SET status = 'FAILED', lease_token = NULL, lease_expires_at = NULL,
                            last_error_code = 'LEASE_EXPIRED_MAX_ATTEMPTS', updated_at = clock_timestamp()
                        WHERE status = 'RUNNING' AND lease_expires_at <= clock_timestamp() AND attempts >= max_attempts
                        """);
            }
            try (var statement = connection.prepareStatement("""
                    WITH candidate AS (
                      SELECT id FROM policy_ingestion.t_policy_ingest_task
                      WHERE attempts < max_attempts AND (
                        (status IN ('PENDING', 'RETRY_WAIT') AND next_attempt_at <= clock_timestamp())
                        OR (status = 'RUNNING' AND lease_expires_at <= clock_timestamp())
                      )
                      ORDER BY next_attempt_at, created_at, id
                      FOR UPDATE SKIP LOCKED LIMIT 1
                    )
                    UPDATE policy_ingestion.t_policy_ingest_task t
                    SET status = 'RUNNING', attempts = t.attempts + 1, lease_token = ?,
                        lease_expires_at = clock_timestamp() + (? * interval '1 millisecond'),
                        updated_at = clock_timestamp()
                    FROM candidate c WHERE t.id = c.id RETURNING t.*
                    """)) {
                statement.setObject(1, token);
                statement.setLong(2, leaseMillis);
                try (var result = statement.executeQuery()) {
                    return result.next() ? Optional.of(map(result)) : Optional.empty();
                }
            }
        }
    }

    public boolean renew(IngestTask task, Duration lease) throws SQLException {
        return ownedUpdate(task, """
                UPDATE policy_ingestion.t_policy_ingest_task
                SET lease_expires_at = clock_timestamp() + (? * interval '1 millisecond'), updated_at = clock_timestamp()
                WHERE id = ? AND status = 'RUNNING' AND lease_token = ? AND lease_expires_at > clock_timestamp()
                """, statement -> statement.setLong(1, positiveMillis(lease)));
    }

    public boolean finish(IngestTask task, String status, String result, String errorCode) throws SQLException {
        if (!java.util.Set.of("SUCCEEDED", "REJECTED", "FAILED").contains(status)) {
            throw new IllegalArgumentException("只能提交终态");
        }
        try (Connection connection = connections.open(); var statement = connection.prepareStatement("""
                UPDATE policy_ingestion.t_policy_ingest_task
                SET status = ?, result = ?::jsonb, last_error_code = ?, lease_token = NULL,
                    lease_expires_at = NULL, updated_at = clock_timestamp()
                WHERE id = ? AND status = 'RUNNING' AND lease_token = ? AND lease_expires_at > clock_timestamp()
                """)) {
            statement.setString(1, status);
            statement.setString(2, result);
            statement.setString(3, errorCode);
            statement.setObject(4, task.id());
            statement.setObject(5, task.leaseToken());
            return statement.executeUpdate() == 1;
        }
    }

    public boolean retry(IngestTask task, Duration delay, String errorCode) throws SQLException {
        if (delay.isNegative()) {
            throw new IllegalArgumentException("重试间隔不能为负数");
        }
        try (Connection connection = connections.open(); var statement = connection.prepareStatement("""
                UPDATE policy_ingestion.t_policy_ingest_task
                SET status = CASE WHEN attempts >= max_attempts THEN 'FAILED' ELSE 'RETRY_WAIT' END,
                    next_attempt_at = clock_timestamp() + (? * interval '1 millisecond'),
                    last_error_code = ?, lease_token = NULL, lease_expires_at = NULL, updated_at = clock_timestamp()
                WHERE id = ? AND status = 'RUNNING' AND lease_token = ? AND lease_expires_at > clock_timestamp()
                """)) {
            statement.setLong(1, delay.toMillis());
            statement.setString(2, errorCode);
            statement.setObject(3, task.id());
            statement.setObject(4, task.leaseToken());
            return statement.executeUpdate() == 1;
        }
    }

    @FunctionalInterface
    private interface Parameters {
        void set(PreparedStatement statement) throws SQLException;
    }

    private boolean ownedUpdate(IngestTask task, String sql, Parameters parameters) throws SQLException {
        try (Connection connection = connections.open(); var statement = connection.prepareStatement(sql)) {
            parameters.set(statement);
            statement.setObject(2, task.id());
            statement.setObject(3, task.leaseToken());
            return statement.executeUpdate() == 1;
        }
    }

    private static long positiveMillis(Duration duration) {
        if (duration.toMillis() <= 0) {
            throw new IllegalArgumentException("租约至少为一毫秒");
        }
        return duration.toMillis();
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static IngestTask map(ResultSet result) throws SQLException {
        return new IngestTask(result.getObject("id", UUID.class), result.getString("operation_key"),
                result.getString("payload"), result.getString("status"), result.getInt("attempts"),
                result.getInt("max_attempts"), result.getObject("lease_token", UUID.class),
                result.getObject("lease_expires_at", OffsetDateTime.class), result.getString("result"),
                result.getString("last_error_code"));
    }
}
