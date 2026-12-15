package com.xinhuo.boaiagent.policy.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import com.xinhuo.boaiagent.policy.document.CorpusFiles;
import com.xinhuo.boaiagent.policy.ingestion.IngestTaskRepository.Connections;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 账号会话历史、收藏与反馈的 PostgreSQL 存储；所有读写都限定 user_id 所有权。 */
public final class PolicyChatRepository {
    private final Connections connections;
    private volatile boolean schemaReady;

    public record ConversationSummary(String id, String title, String mode, String createdAt, String updatedAt) { }
    public record MessageView(String id, String role, String mode, String content, JsonNode sources, int ordinal, String createdAt) { }
    public record ConversationDetail(ConversationSummary conversation, List<MessageView> messages) { }
    public record SavedTurn(String conversationId, String title, String userMessageId, String assistantMessageId) { }
    public record FavoriteView(String id, String messageId, String conversationId, String question, String answer,
                               JsonNode sources, String createdAt) { }
    public record FeedbackView(String id, String messageId, String conversationId, int rating, String comment,
                               String createdAt, String updatedAt) { }
    public record ChatMessageRow(String role, String content) { }

    public PolicyChatRepository(Connections connections) { this.connections = connections; }

    private void ensureSchema() {
        if (schemaReady) return;
        synchronized (this) {
            if (schemaReady) return;
            try { initializeSchema(); schemaReady = true; }
            catch (SQLException | IOException e) {
                throw new AuthFailure(503, "CHAT_STORAGE_UNAVAILABLE", "会话存储暂时不可用，请稍后再试");
            }
        }
    }

    public void initializeSchema() throws SQLException, IOException {
        String script;
        try (var input = getClass().getResourceAsStream("/db/policy-chat/V001__create_chat.sql")) {
            if (input == null) throw new IOException("未找到会话迁移脚本");
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        String checksum = CorpusFiles.hash(script.getBytes(StandardCharsets.UTF_8));
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, "SELECT pg_advisory_xact_lock(71420261151)");
                execute(connection, "CREATE SCHEMA IF NOT EXISTS policy_chat");
                execute(connection, """
                        CREATE TABLE IF NOT EXISTS policy_chat.schema_migration
                        (version INTEGER PRIMARY KEY, checksum CHAR(64) NOT NULL,
                         applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp())
                        """);
                try (var statement = connection.prepareStatement("SELECT checksum FROM policy_chat.schema_migration WHERE version=1")) {
                    try (var result = statement.executeQuery()) {
                        if (result.next()) {
                            if (!checksum.equals(result.getString(1))) throw new IllegalStateException("已执行脚本不可修改，请新增迁移");
                            connection.commit();
                            return;
                        }
                    }
                }
                execute(connection, script);
                try (var statement = connection.prepareStatement("INSERT INTO policy_chat.schema_migration(version,checksum) VALUES(1,?)")) {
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

    public List<ConversationSummary> listConversations(UUID userId) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("""
                     SELECT id,title,mode,created_at,updated_at FROM policy_chat.t_conversation
                     WHERE user_id=? ORDER BY updated_at DESC, id LIMIT 100
                     """)) {
            statement.setObject(1, userId);
            List<ConversationSummary> result = new ArrayList<>();
            try (var rs = statement.executeQuery()) {
                while (rs.next()) result.add(summary(rs));
            }
            return result;
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public Optional<ConversationDetail> findConversation(UUID userId, String conversationId) {
        ensureSchema();
        try (Connection connection = connections.open()) {
            ConversationSummary summary = null;
            try (var statement = connection.prepareStatement(
                    "SELECT id,title,mode,created_at,updated_at FROM policy_chat.t_conversation WHERE user_id=? AND id=?")) {
                statement.setObject(1, userId);
                statement.setString(2, conversationId);
                try (var rs = statement.executeQuery()) {
                    if (rs.next()) summary = summary(rs);
                }
            }
            if (summary == null) return Optional.empty();
            List<MessageView> messages = new ArrayList<>();
            try (var statement = connection.prepareStatement("""
                    SELECT id,role,mode,content,sources,ordinal,created_at FROM policy_chat.t_message
                    WHERE user_id=? AND conversation_id=? ORDER BY ordinal, id
                    """)) {
                statement.setObject(1, userId);
                statement.setString(2, conversationId);
                try (var rs = statement.executeQuery()) {
                    while (rs.next()) {
                        messages.add(new MessageView(
                                rs.getObject("id", UUID.class).toString(),
                                rs.getString("role"), rs.getString("mode"), rs.getString("content"),
                                CorpusFiles.JSON.readTree(rs.getString("sources")),
                                rs.getInt("ordinal"), instant(rs, "created_at")));
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("会话来源数据损坏", e);
            }
            return Optional.of(new ConversationDetail(summary, List.copyOf(messages)));
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public SavedTurn saveTurn(UUID userId, String conversationId, String mode, String userContent,
                              String assistantContent, JsonNode sources) {
        ensureSchema();
        String title = titleOf(userContent);
        String sourcesJson = sources == null ? "[]" : sources.toString();
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.prepareStatement("""
                        INSERT INTO policy_chat.t_conversation(user_id,id,title,mode) VALUES(?,?,?,?)
                        ON CONFLICT(user_id,id) DO UPDATE SET updated_at=clock_timestamp(), mode=EXCLUDED.mode
                        """)) {
                    statement.setObject(1, userId);
                    statement.setString(2, conversationId);
                    statement.setString(3, title);
                    statement.setString(4, mode);
                    statement.executeUpdate();
                }
                try (var lock = connection.prepareStatement(
                        "SELECT title FROM policy_chat.t_conversation WHERE user_id=? AND id=? FOR UPDATE")) {
                    lock.setObject(1, userId);
                    lock.setString(2, conversationId);
                    try (var rs = lock.executeQuery()) {
                        if (rs.next()) title = rs.getString(1);
                    }
                }
                int nextOrdinal;
                try (var statement = connection.prepareStatement(
                        "SELECT COALESCE(MAX(ordinal), -1) + 1 FROM policy_chat.t_message WHERE user_id=? AND conversation_id=?")) {
                    statement.setObject(1, userId);
                    statement.setString(2, conversationId);
                    try (var rs = statement.executeQuery()) {
                        rs.next();
                        nextOrdinal = rs.getInt(1);
                    }
                }
                UUID userMessageId = UUID.randomUUID();
                UUID assistantMessageId = UUID.randomUUID();
                try (var statement = connection.prepareStatement("""
                        INSERT INTO policy_chat.t_message(id,user_id,conversation_id,role,mode,content,sources,ordinal)
                        VALUES(?,?,?,?,?,?,?::jsonb,?)
                        """)) {
                    statement.setObject(1, userMessageId);
                    statement.setObject(2, userId);
                    statement.setString(3, conversationId);
                    statement.setString(4, "USER");
                    statement.setString(5, mode);
                    statement.setString(6, userContent == null ? "" : userContent);
                    statement.setString(7, "[]");
                    statement.setInt(8, nextOrdinal);
                    statement.executeUpdate();
                    statement.setObject(1, assistantMessageId);
                    statement.setString(4, "ASSISTANT");
                    statement.setString(6, assistantContent == null ? "" : assistantContent);
                    statement.setString(7, sourcesJson);
                    statement.setInt(8, nextOrdinal + 1);
                    statement.executeUpdate();
                }
                connection.commit();
                return new SavedTurn(conversationId, title, userMessageId.toString(), assistantMessageId.toString());
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public boolean renameConversation(UUID userId, String conversationId, String title) {
        ensureSchema();
        String clean = title == null ? "" : title.trim();
        if (clean.isEmpty() || clean.length() > 100) throw new IllegalArgumentException("会话标题需为 1-100 个字符");
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement(
                     "UPDATE policy_chat.t_conversation SET title=?, updated_at=clock_timestamp() WHERE user_id=? AND id=?")) {
            statement.setString(1, clean);
            statement.setObject(2, userId);
            statement.setString(3, conversationId);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public boolean deleteConversation(UUID userId, String conversationId) {
        ensureSchema();
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.prepareStatement("DELETE FROM policy_chat.t_feedback WHERE user_id=? AND conversation_id=?")) {
                    statement.setObject(1, userId); statement.setString(2, conversationId); statement.executeUpdate();
                }
                try (var statement = connection.prepareStatement("DELETE FROM policy_chat.t_message WHERE user_id=? AND conversation_id=?")) {
                    statement.setObject(1, userId); statement.setString(2, conversationId); statement.executeUpdate();
                }
                int deleted;
                try (var statement = connection.prepareStatement("DELETE FROM policy_chat.t_conversation WHERE user_id=? AND id=?")) {
                    statement.setObject(1, userId); statement.setString(2, conversationId);
                    deleted = statement.executeUpdate();
                }
                connection.commit();
                return deleted > 0;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public List<ChatMessageRow> recentMessages(UUID userId, String conversationId, int limit) {
        ensureSchema();
        int safeLimit = Math.max(1, Math.min(limit, 100));
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("""
                     SELECT role,content FROM (
                       SELECT role,content,ordinal FROM policy_chat.t_message
                       WHERE user_id=? AND conversation_id=? ORDER BY ordinal DESC LIMIT ?
                     ) recent ORDER BY ordinal ASC
                     """)) {
            statement.setObject(1, userId);
            statement.setString(2, conversationId);
            statement.setInt(3, safeLimit);
            List<ChatMessageRow> rows = new ArrayList<>();
            try (var rs = statement.executeQuery()) {
                while (rs.next()) rows.add(new ChatMessageRow(rs.getString(1), rs.getString(2)));
            }
            return rows;
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public FavoriteView addFavorite(UUID userId, UUID messageId) {
        ensureSchema();
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                String conversationId;
                String answer;
                String sourcesJson;
                int ordinal;
                try (var statement = connection.prepareStatement("""
                        SELECT conversation_id,content,sources,ordinal FROM policy_chat.t_message
                        WHERE user_id=? AND id=? AND role='ASSISTANT'
                        """)) {
                    statement.setObject(1, userId);
                    statement.setObject(2, messageId);
                    try (var rs = statement.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("回答消息不存在或尚未保存");
                        conversationId = rs.getString(1);
                        answer = rs.getString(2);
                        sourcesJson = rs.getString(3);
                        ordinal = rs.getInt(4);
                    }
                }
                String question = "";
                try (var statement = connection.prepareStatement("""
                        SELECT content FROM policy_chat.t_message WHERE user_id=? AND conversation_id=?
                        AND ordinal < ? AND role='USER' ORDER BY ordinal DESC LIMIT 1
                        """)) {
                    statement.setObject(1, userId);
                    statement.setString(2, conversationId);
                    statement.setInt(3, ordinal);
                    try (var rs = statement.executeQuery()) {
                        if (rs.next()) question = rs.getString(1);
                    }
                }
                UUID favoriteId;
                try (var statement = connection.prepareStatement("""
                        INSERT INTO policy_chat.t_favorite(id,user_id,message_id,conversation_id,question,answer,sources)
                        VALUES(?,?,?,?,?,?,?::jsonb)
                        ON CONFLICT(user_id,message_id) DO NOTHING
                        """)) {
                    favoriteId = UUID.randomUUID();
                    statement.setObject(1, favoriteId);
                    statement.setObject(2, userId);
                    statement.setObject(3, messageId);
                    statement.setString(4, conversationId);
                    statement.setString(5, question);
                    statement.setString(6, answer);
                    statement.setString(7, sourcesJson);
                    statement.executeUpdate();
                }
                FavoriteView view;
                try (var statement = connection.prepareStatement("""
                        SELECT id,message_id,conversation_id,question,answer,sources,created_at
                        FROM policy_chat.t_favorite WHERE user_id=? AND message_id=?
                        """)) {
                    statement.setObject(1, userId);
                    statement.setObject(2, messageId);
                    try (var rs = statement.executeQuery()) {
                        rs.next();
                        view = favoriteView(rs);
                    }
                }
                connection.commit();
                return view;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw storageError(e);
        } catch (IOException e) {
            throw new IllegalStateException("收藏来源数据读取失败", e);
        }
    }

    public List<FavoriteView> listFavorites(UUID userId) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("""
                     SELECT id,message_id,conversation_id,question,answer,sources,created_at
                     FROM policy_chat.t_favorite WHERE user_id=? ORDER BY created_at DESC, id LIMIT 200
                     """)) {
            statement.setObject(1, userId);
            List<FavoriteView> result = new ArrayList<>();
            try (var rs = statement.executeQuery()) {
                while (rs.next()) result.add(favoriteView(rs));
            }
            return result;
        } catch (SQLException e) {
            throw storageError(e);
        } catch (IOException e) {
            throw new IllegalStateException("收藏来源数据读取失败", e);
        }
    }

    public boolean removeFavorite(UUID userId, UUID messageId) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("DELETE FROM policy_chat.t_favorite WHERE user_id=? AND message_id=?")) {
            statement.setObject(1, userId);
            statement.setObject(2, messageId);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public FeedbackView upsertFeedback(UUID userId, UUID messageId, int rating, String comment) {
        ensureSchema();
        if (rating != 1 && rating != -1) throw new IllegalArgumentException("反馈类型只能为有用或无用的");
        String cleanComment = comment == null ? null : comment.trim();
        if (cleanComment != null && cleanComment.length() > 500) throw new IllegalArgumentException("反馈说明不能超过 500 字");
        if (cleanComment != null && cleanComment.isEmpty()) cleanComment = null;
        try (Connection connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                String conversationId;
                try (var statement = connection.prepareStatement(
                        "SELECT conversation_id FROM policy_chat.t_message WHERE user_id=? AND id=? AND role='ASSISTANT'")) {
                    statement.setObject(1, userId);
                    statement.setObject(2, messageId);
                    try (var rs = statement.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("回答消息不存在或尚未保存");
                        conversationId = rs.getString(1);
                    }
                }
                try (var statement = connection.prepareStatement("""
                        INSERT INTO policy_chat.t_feedback(id,user_id,message_id,conversation_id,rating,comment)
                        VALUES(?,?,?,?,?,?)
                        ON CONFLICT(user_id,message_id) DO UPDATE SET
                          rating=EXCLUDED.rating, comment=EXCLUDED.comment, updated_at=clock_timestamp()
                        """)) {
                    statement.setObject(1, UUID.randomUUID());
                    statement.setObject(2, userId);
                    statement.setObject(3, messageId);
                    statement.setString(4, conversationId);
                    statement.setInt(5, rating);
                    statement.setString(6, cleanComment);
                    statement.executeUpdate();
                }
                FeedbackView view;
                try (var statement = connection.prepareStatement("""
                        SELECT id,message_id,conversation_id,rating,comment,created_at,updated_at
                        FROM policy_chat.t_feedback WHERE user_id=? AND message_id=?
                        """)) {
                    statement.setObject(1, userId);
                    statement.setObject(2, messageId);
                    try (var rs = statement.executeQuery()) {
                        rs.next();
                        view = feedbackView(rs);
                    }
                }
                connection.commit();
                return view;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    public List<FeedbackView> listFeedback(UUID userId) {
        ensureSchema();
        try (Connection connection = connections.open();
             var statement = connection.prepareStatement("""
                     SELECT id,message_id,conversation_id,rating,comment,created_at,updated_at
                     FROM policy_chat.t_feedback WHERE user_id=? ORDER BY updated_at DESC, id LIMIT 500
                     """)) {
            statement.setObject(1, userId);
            List<FeedbackView> result = new ArrayList<>();
            try (var rs = statement.executeQuery()) {
                while (rs.next()) result.add(feedbackView(rs));
            }
            return result;
        } catch (SQLException e) {
            throw storageError(e);
        }
    }

    private static ConversationSummary summary(ResultSet rs) throws SQLException {
        return new ConversationSummary(rs.getString("id"), rs.getString("title"), rs.getString("mode"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static FavoriteView favoriteView(ResultSet rs) throws SQLException, IOException {
        return new FavoriteView(rs.getObject("id", UUID.class).toString(),
                rs.getObject("message_id", UUID.class).toString(),
                rs.getString("conversation_id"), rs.getString("question"), rs.getString("answer"),
                CorpusFiles.JSON.readTree(rs.getString("sources")), instant(rs, "created_at"));
    }

    private static FeedbackView feedbackView(ResultSet rs) throws SQLException {
        return new FeedbackView(rs.getObject("id", UUID.class).toString(),
                rs.getObject("message_id", UUID.class).toString(),
                rs.getString("conversation_id"), rs.getInt("rating"), rs.getString("comment"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static String instant(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant().toString();
    }

    private static String titleOf(String content) {
        String clean = content == null ? "" : content.replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return "新对话";
        return clean.length() > 60 ? clean.substring(0, 60) : clean;
    }

    private static AuthFailure storageError(SQLException e) {
        return new AuthFailure(503, "CHAT_STORAGE_UNAVAILABLE", "会话存储暂时不可用，请稍后再试");
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }
}
