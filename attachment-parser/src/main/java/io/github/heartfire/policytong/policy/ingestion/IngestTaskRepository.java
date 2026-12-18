package io.github.heartfire.policytong.policy.ingestion;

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

    private static final String[] MIGRATIONS = {
            "/db/policy-ingestion/V001__create_ingest_task.sql",
            "/db/policy-ingestion/V002__attachment_parse_task.sql",
            "/db/policy-ingestion/V003__pipeline_job.sql"
    };
    public static final String TASK_VALIDATE_MANIFEST = "VALIDATE_MANIFEST";
    public static final String TASK_PARSE_ATTACHMENT = "PARSE_ATTACHMENT";
    private static final java.util.Set<String> TASK_TYPES = java.util.Set.of(TASK_VALIDATE_MANIFEST, TASK_PARSE_ATTACHMENT);

    /** 显式建表并核对迁移版本，不随应用自动执行。 */
    public void initializeSchema() throws SQLException, IOException {
        String[] scripts = new String[MIGRATIONS.length];
        for (int i = 0; i < MIGRATIONS.length; i++) {
            try (var input = getClass().getResourceAsStream(MIGRATIONS[i])) {
                if (input == null) {
                    throw new IOException("未找到任务表迁移文件：" + MIGRATIONS[i]);
                }
                scripts[i] = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            }
        }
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
                for (int index = 0; index < scripts.length; index++) {
                    int version = index + 1;
                    String script = scripts[index];
                    String checksum = sha256(script);
                    boolean applied = false;
                    try (var statement = connection.prepareStatement(
                            "SELECT checksum FROM policy_ingestion.schema_migration WHERE version = ?")) {
                        statement.setInt(1, version);
                        try (var result = statement.executeQuery()) {
                            if (result.next()) {
                                if (!checksum.equals(result.getString(1))) {
                                    throw new IllegalStateException("迁移内容已变化，请新增迁移版本：" + version);
                                }
                                applied = true;
                            }
                        }
                    }
                    if (applied) {
                        continue;
                    }
                    try (var statement = connection.createStatement()) {
                        statement.execute(script);
                    }
                    try (var statement = connection.prepareStatement(
                            "INSERT INTO policy_ingestion.schema_migration (version, checksum) VALUES (?, ?)")) {
                        statement.setInt(1, version);
                        statement.setString(2, checksum);
                        statement.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    public IngestTask submit(String operationKey, String payload, int maxAttempts) throws SQLException {
        return submit(TASK_VALIDATE_MANIFEST, operationKey, payload, maxAttempts);
    }

    public IngestTask submit(String taskType, String operationKey, String payload, int maxAttempts) throws SQLException {
        if (!TASK_TYPES.contains(taskType)) {
            throw new IllegalArgumentException("不支持的任务类型：" + taskType);
        }
        if (operationKey == null || operationKey.isBlank() || operationKey.length() > 200
                || maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("操作键需为非空文本且不超过 200 字符，尝试次数为 1 至 10 次");
        }
        String hash = sha256(payload);
        try (Connection connection = connections.open()) {
            try (var statement = connection.prepareStatement("""
                    INSERT INTO policy_ingestion.t_policy_ingest_task
                      (id, task_type, operation_key, payload, payload_hash, max_attempts)
                    VALUES (?, ?, ?, ?::jsonb, ?, ?)
                    ON CONFLICT (task_type, operation_key) DO NOTHING
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setString(2, taskType);
                statement.setString(3, operationKey);
                statement.setString(4, payload);
                statement.setString(5, hash);
                statement.setInt(6, maxAttempts);
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("""
                    SELECT * FROM policy_ingestion.t_policy_ingest_task
                    WHERE task_type = ? AND operation_key = ?
                    """)) {
                statement.setString(1, taskType);
                statement.setString(2, operationKey);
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
        return claim(null, lease);
    }

    /** 按任务类型领取；多类 Worker 并行时互不抢占，SKIP LOCKED 保证并发安全。 */
    public Optional<IngestTask> claim(String taskType, Duration lease) throws SQLException {
        if (taskType != null && !TASK_TYPES.contains(taskType)) {
            throw new IllegalArgumentException("不支持的任务类型：" + taskType);
        }
        long leaseMillis = positiveMillis(lease);
        UUID token = UUID.randomUUID();
        try (Connection connection = connections.open()) {
            // 最后一次尝试中断后，也要收敛为失败。
            try (var statement = connection.prepareStatement("""
                    UPDATE policy_ingestion.t_policy_ingest_task
                    SET status = 'FAILED', lease_token = NULL, lease_expires_at = NULL,
                        last_error_code = 'LEASE_EXPIRED_MAX_ATTEMPTS', updated_at = clock_timestamp()
                    WHERE status = 'RUNNING' AND lease_expires_at <= clock_timestamp() AND attempts >= max_attempts
                      AND (?::text IS NULL OR task_type = ?)
                    """)) {
                statement.setString(1, taskType);
                statement.setString(2, taskType);
                statement.executeUpdate();
            }
            try (var statement = connection.prepareStatement("""
                    WITH candidate AS (
                      SELECT id FROM policy_ingestion.t_policy_ingest_task
                      WHERE attempts < max_attempts AND (?::text IS NULL OR task_type = ?) AND (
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
                statement.setString(1, taskType);
                statement.setString(2, taskType);
                statement.setObject(3, token);
                statement.setLong(4, leaseMillis);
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
