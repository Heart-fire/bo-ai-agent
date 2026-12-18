package io.github.heartfire.policytong.policy.preparation;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.ingestion.IngestTaskRepository.Connections;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** 用户确认和任务创建在同一事务完成。 */
public final class PreparationRepository {
    private final Connections connections;
    public PreparationRepository(Connections connections) { this.connections = connections; }

    public record Draft(UUID id, String state, JsonNode snapshot, String payloadHash, String expiresAt) { }
    public record Task(UUID id, UUID draftId, JsonNode snapshot, List<Integer> preparedItems, int revision,
                       String state, String confirmedAt) { }

    public void initializeSchema() throws SQLException, IOException {
        String script;
        try (var input = getClass().getResourceAsStream("/db/policy-preparation/V001__create_preparation.sql")) {
            if (input == null) throw new IOException("未找到准备任务迁移脚本");
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        String checksum = CorpusFiles.hash(script.getBytes(StandardCharsets.UTF_8));
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, "SELECT pg_advisory_xact_lock(71420261131)");
                execute(connection, "CREATE SCHEMA IF NOT EXISTS policy_preparation");
                execute(connection, """
                        CREATE TABLE IF NOT EXISTS policy_preparation.schema_migration
                        (version INTEGER PRIMARY KEY,checksum CHAR(64) NOT NULL,
                         applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp())
                        """);
                try (var statement = connection.prepareStatement("SELECT checksum FROM policy_preparation.schema_migration WHERE version=1");
                     var result = statement.executeQuery()) {
                    if (result.next()) {
                        if (!checksum.equals(result.getString(1))) throw new IllegalStateException("已执行脚本不可修改，请新增迁移");
                        connection.commit(); return;
                    }
                }
                execute(connection, script);
                execute(connection, "INSERT INTO policy_preparation.schema_migration(version,checksum) VALUES(1,?)", checksum);
                connection.commit();
            } catch (SQLException | RuntimeException e) { connection.rollback(); throw e; }
        }
    }

    public Draft createDraft(String owner, String state, PreparationModels.Snapshot snapshot) throws SQLException, IOException {
        String payload = CorpusFiles.JSON.writeValueAsString(snapshot);
        String hash = CorpusFiles.hash(payload.getBytes(StandardCharsets.UTF_8));
        UUID id = UUID.randomUUID();
        try (var connection = connections.open()) {
            execute(connection, """
                    INSERT INTO policy_preparation.t_preparation_draft(id,owner_hash,state,payload,payload_hash)
                    VALUES(?,?,?,?::jsonb,?)
                    """, id, owner, state, payload, hash);
            return draft(connection, owner, id, false);
        }
    }

    public Draft findDraft(String owner, UUID id) throws SQLException, IOException {
        try (var connection = connections.open()) { return draft(connection, owner, id, false); }
    }

    public Task confirm(String owner, UUID draftId, PreparationModels.Confirm command) throws SQLException, IOException {
        if (command == null || command.operationKey() == null || !command.operationKey().matches("[A-Za-z0-9_-]{1,100}")
                || command.payloadHash() == null || !command.payloadHash().matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("确认需要有效操作键和原草稿摘要");
        if (!command.acknowledgeUncertainty()) throw failure("ACKNOWLEDGEMENT_REQUIRED", "请先确认已核对清单及其待核实事项");
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                // 同用户操作键串行，避免两个草稿复用相同键。
                execute(connection, "SELECT pg_advisory_xact_lock(?)", CorpusFiles.id(owner + command.operationKey()).getMostSignificantBits());
                Draft draft = draft(connection, owner, draftId, true);
                if (!draft.payloadHash().equals(command.payloadHash())) throw failure("DRAFT_CHANGED", "确认摘要与当前草稿不一致，请刷新");
                try (var statement = connection.prepareStatement("SELECT * FROM policy_preparation.t_preparation_task WHERE owner_hash=? AND (operation_key=? OR draft_id=?)")) {
                    statement.setString(1, owner); statement.setString(2, command.operationKey()); statement.setObject(3, draftId);
                    try (var result = statement.executeQuery()) {
                        Task existing = null;
                        while (result.next()) {
                            if (!draftId.equals(result.getObject("draft_id", UUID.class)))
                                throw failure("OPERATION_KEY_REUSED", "此操作键已用于其他草稿");
                            existing = task(result);
                        }
                        if (existing != null) { connection.commit(); return existing; }
                    }
                }
                if (!"READY".equals(draft.state())) throw failure("DRAFT_NOT_READY", "草稿仍缺少条件或依据，暂不能保存任务");
                try (var statement = connection.prepareStatement("SELECT expires_at > clock_timestamp() FROM policy_preparation.t_preparation_draft WHERE id=?")) {
                    statement.setObject(1, draftId);
                    try (var result = statement.executeQuery()) {
                        result.next(); if (!result.getBoolean(1)) throw failure("DRAFT_EXPIRED", "草稿已过期，请重新生成并核对");
                    }
                }
                checkEvidence(connection, draft.snapshot());
                UUID taskId = UUID.randomUUID();
                execute(connection, """
                        INSERT INTO policy_preparation.t_preparation_task
                        (id,owner_hash,draft_id,operation_key,confirmed_hash,uncertainty_acknowledged,payload)
                        VALUES(?,?,?,?,?,true,?::jsonb)
                        """, taskId, owner, draftId, command.operationKey(), draft.payloadHash(), draft.snapshot().toString());
                Task task = findTask(connection, owner, taskId);
                connection.commit(); return task;
            } catch (SQLException | IOException | RuntimeException e) { connection.rollback(); throw e; }
        }
    }

    private void checkEvidence(Connection connection, JsonNode snapshot) throws SQLException {
        var evidence = snapshot.path("evidence");
        if (!evidence.isArray() || evidence.isEmpty()) throw failure("EVIDENCE_CHANGED", "未找到可复核的证据快照");
        for (JsonNode item : evidence) {
            try (var statement = connection.prepareStatement("""
                    SELECT i.version_id,s.id,s.manifest_entry->>'raw_sha256' AS raw_sha256
                    FROM policy_corpus.t_document_index i
                    JOIN policy_corpus.t_policy_version v ON v.id=i.version_id
                    JOIN policy_corpus.t_source_capture s ON s.id=v.origin_capture_id
                    JOIN policy_corpus.t_policy_chunk c ON c.version_id=v.id AND c.id=?
                    WHERE i.document_id=? AND i.profile_id=? FOR SHARE OF i
                    """)) {
                try {
                    statement.setObject(1, UUID.fromString(item.path("chunkId").asText()));
                    statement.setObject(2, UUID.fromString(item.path("documentId").asText()));
                    statement.setString(3, item.path("profileId").asText());
                } catch (IllegalArgumentException e) { throw failure("EVIDENCE_CHANGED", "资料缺少持久版本，请重新检索"); }
                try (var result = statement.executeQuery()) {
                    if (!result.next() || !item.path("versionId").asText().equals(result.getString(1))
                            || !item.path("captureId").asText().equals(result.getString(2))
                            || !item.path("rawSha256").asText().equals(result.getString(3)))
                        throw failure("EVIDENCE_CHANGED", "引用版本已更新或撤回，请重新生成清单");
                }
            }
        }
    }

    public List<Task> listTasks(String owner) throws SQLException, IOException {
        try (var connection = connections.open(); var statement = connection.prepareStatement("""
                SELECT * FROM policy_preparation.t_preparation_task WHERE owner_hash=?
                ORDER BY confirmed_at DESC,id LIMIT 50
                """)) {
            statement.setString(1, owner);
            List<Task> result = new ArrayList<>();
            try (var rows = statement.executeQuery()) { while (rows.next()) result.add(task(rows)); }
            return List.copyOf(result);
        }
    }

    public Task findTask(String owner, UUID id) throws SQLException, IOException {
        try (var connection = connections.open()) { return findTask(connection, owner, id); }
    }

    public Task progress(String owner, UUID id, PreparationModels.Progress command) throws SQLException, IOException {
        if (command == null || command.revision() < 0 || command.itemIndex() < 0) throw new IllegalArgumentException("准备进度参数不正确");
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                Task task;
                try (var statement = connection.prepareStatement("SELECT * FROM policy_preparation.t_preparation_task WHERE id=? AND owner_hash=? FOR UPDATE")) {
                    statement.setObject(1, id); statement.setString(2, owner);
                    try (var result = statement.executeQuery()) {
                        if (!result.next()) throw notFound(); task = task(result);
                    }
                }
                if (task.revision() != command.revision()) throw failure("PROGRESS_CHANGED", "进度已更新，请刷新后重试");
                if (command.itemIndex() >= task.snapshot().path("proposal").path("items").size()) throw new IllegalArgumentException("材料序号不存在");
                var prepared = new java.util.TreeSet<>(task.preparedItems());
                if (command.prepared()) prepared.add(command.itemIndex()); else prepared.remove(command.itemIndex());
                try (var statement = connection.prepareStatement("UPDATE policy_preparation.t_preparation_task SET prepared_items=?,revision=revision+1,updated_at=clock_timestamp() WHERE id=? AND owner_hash=?")) {
                    statement.setArray(1, connection.createArrayOf("integer", prepared.toArray()));
                    statement.setObject(2, id); statement.setString(3, owner); statement.executeUpdate();
                }
                Task updated = findTask(connection, owner, id);
                connection.commit(); return updated;
            } catch (SQLException | IOException | RuntimeException e) { connection.rollback(); throw e; }
        }
    }

    private Draft draft(Connection connection, String owner, UUID id, boolean lock) throws SQLException, IOException {
        try (var statement = connection.prepareStatement("SELECT * FROM policy_preparation.t_preparation_draft WHERE id=? AND owner_hash=?" + (lock ? " FOR UPDATE" : ""))) {
            statement.setObject(1, id); statement.setString(2, owner);
            try (var result = statement.executeQuery()) {
                if (!result.next()) throw notFound();
                return new Draft(id, result.getString("state"), CorpusFiles.JSON.readTree(result.getString("payload")),
                        result.getString("payload_hash"), result.getObject("expires_at", OffsetDateTime.class).toString());
            }
        }
    }

    private Task findTask(Connection connection, String owner, UUID id) throws SQLException, IOException {
        try (var statement = connection.prepareStatement("SELECT * FROM policy_preparation.t_preparation_task WHERE id=? AND owner_hash=?")) {
            statement.setObject(1, id); statement.setString(2, owner);
            try (var result = statement.executeQuery()) { if (!result.next()) throw notFound(); return task(result); }
        }
    }

    private Task task(ResultSet result) throws SQLException, IOException {
        JsonNode snapshot = CorpusFiles.JSON.readTree(result.getString("payload"));
        Integer[] indices = (Integer[]) result.getArray("prepared_items").getArray();
        int count = snapshot.path("proposal").path("items").size();
        return new Task(result.getObject("id", UUID.class), result.getObject("draft_id", UUID.class), snapshot,
                List.copyOf(Arrays.asList(indices)), result.getInt("revision"),
                indices.length == count && count > 0 ? "READY_TO_CHECK" : "PREPARING",
                result.getObject("confirmed_at", OffsetDateTime.class).toString());
    }

    private static PreparationFailure failure(String code, String message) { return new PreparationFailure(409, code, message); }
    private static PreparationFailure notFound() { return new PreparationFailure(404, "NOT_FOUND", "未找到此草稿或任务"); }
    private static void execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            statement.execute();
        }
    }
}
