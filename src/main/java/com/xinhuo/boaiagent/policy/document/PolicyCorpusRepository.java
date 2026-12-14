package com.xinhuo.boaiagent.policy.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.xinhuo.boaiagent.policy.ingestion.IngestTaskRepository.Connections;
import com.xinhuo.boaiagent.policy.parsing.HtmlPolicyParser;
import org.springframework.ai.document.Document;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** 小事务发布，解析和模型调用在事务外完成。 */
public final class PolicyCorpusRepository {
    private final Connections connections;

    public record Profile(String id, String provider, String model, String revision, int dimensions, String textRecipe) {
        public Profile {
            for (String value : List.of(id, provider, model, revision, textRecipe))
                if (value.isBlank()) throw new IllegalArgumentException("向量空间配置不能为空");
            if (dimensions < 1 || dimensions > 2000) throw new IllegalArgumentException("向量维度必须为1至2000");
        }
    }

    public PolicyCorpusRepository(Connections connections) { this.connections = connections; }

    public void initializeSchema() throws SQLException, IOException {
        String script;
        try (var input = getClass().getResourceAsStream("/db/policy-corpus/V001__create_corpus.sql")) {
            if (input == null) throw new IOException("未找到资料库建表脚本");
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        String checksum = CorpusFiles.hash(script.getBytes(StandardCharsets.UTF_8));
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, "SELECT pg_advisory_xact_lock(71420261130)");
                execute(connection, "CREATE EXTENSION IF NOT EXISTS vector");
                execute(connection, "CREATE SCHEMA IF NOT EXISTS policy_corpus");
                execute(connection, """
                        CREATE TABLE IF NOT EXISTS policy_corpus.schema_migration
                        (version INTEGER PRIMARY KEY, checksum CHAR(64) NOT NULL,
                         applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp())
                        """);
                try (var statement = connection.prepareStatement("SELECT checksum FROM policy_corpus.schema_migration WHERE version=1");
                     var result = statement.executeQuery()) {
                    if (result.next()) {
                        if (!checksum.equals(result.getString(1))) throw new IllegalStateException("已执行脚本不可修改，请新增迁移");
                        connection.commit();
                        return;
                    }
                }
                execute(connection, script);
                execute(connection, "INSERT INTO policy_corpus.schema_migration(version,checksum) VALUES(1,?)", checksum);
                connection.commit();
            } catch (SQLException | RuntimeException e) { connection.rollback(); throw e; }
        }
    }

    public void ensureProfile(Profile profile) throws SQLException {
        try (var connection = connections.open()) { ensureProfile(connection, profile); }
    }

    private void ensureProfile(Connection connection, Profile p) throws SQLException {
        execute(connection, """
                INSERT INTO policy_corpus.t_embedding_profile(id,provider,model,revision,dimensions,text_recipe)
                VALUES(?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """, p.id(), p.provider(), p.model(), p.revision(), p.dimensions(), p.textRecipe());
        verifyProfile(connection, p);
    }

    private void verifyProfile(Connection connection, Profile p) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT provider,model,revision,dimensions,text_recipe FROM policy_corpus.t_embedding_profile WHERE id=?")) {
            statement.setString(1, p.id());
            try (var result = statement.executeQuery()) {
                if (!result.next() || !p.provider().equals(result.getString(1)) || !p.model().equals(result.getString(2))
                        || !p.revision().equals(result.getString(3)) || p.dimensions() != result.getInt(4)
                        || !p.textRecipe().equals(result.getString(5)))
                    throw new IllegalArgumentException("同一profile已绑定其他模型或配方，请使用新标识");
            }
        }
    }

    public UUID save(Path root, JsonNode entry, HtmlPolicyParser.Parsed parsed, Profile profile,
                     List<float[]> vectors, String state, String error) throws SQLException, IOException {
        return save(root.toRealPath().toString(), entry, parsed, profile, vectors, state, error);
    }

    /** datasetRoot 为存储位置标识（本地绝对路径或 minio://bucket/prefix）。 */
    public UUID save(String datasetRoot, JsonNode entry, HtmlPolicyParser.Parsed parsed, Profile profile,
                     List<float[]> vectors, String state, String error) throws SQLException, IOException {
        String source = entry.path("source_id").asText();
        String url = entry.path("url").asText();
        String batch = entry.path("batch_id").asText();
        OffsetDateTime observed = OffsetDateTime.parse(entry.path("fetched_at").asText());
        UUID captureId = CorpusFiles.id(source + "\n" + batch + "\n" + url + "\n" + observed.toInstant());
        String payload = CorpusFiles.JSON.writeValueAsString(entry);
        String hash = CorpusFiles.hash(payload.getBytes(StandardCharsets.UTF_8));
        boolean indexed = profile != null && parsed != null;
        if (indexed) {
            if (vectors == null || vectors.size() != parsed.blocks().size()) throw new IllegalArgumentException("向量与片段数量不一致");
            vectors.forEach(vector -> vectorLiteral(vector, profile.dimensions()));
        }
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                // 同一来源观察串行登记，重复提交不得改写原始输入。
                execute(connection, "SELECT pg_advisory_xact_lock(?)", captureId.getMostSignificantBits());
                try (var statement = connection.prepareStatement("SELECT entry_hash,dataset_root FROM policy_corpus.t_source_capture WHERE id=?")) {
                    statement.setObject(1, captureId);
                    try (var result = statement.executeQuery()) {
                        if (result.next() && (!hash.equals(result.getString(1)) || !datasetRoot.equals(result.getString(2))))
                            throw new IllegalArgumentException("同一抓取观察的清单内容已变化，请使用新批次");
                    }
                }
                UUID versionId = null;
                UUID documentId = null;
                if (indexed) ensureProfile(connection, profile);
                if (parsed != null) {
                    String externalId = entry.path("external_id").asText("");
                    String identity = externalId.isBlank() ? "url:" + url : "id:" + externalId;
                    documentId = CorpusFiles.id(source + "\n" + identity);
                    versionId = CorpusFiles.id(documentId + "\n" + parsed.recipe() + "\n" + parsed.contentHash());
                    execute(connection, """
                            INSERT INTO policy_corpus.t_policy_document(id,source_id,identity_key,identity_basis)
                            VALUES(?,?,?,?) ON CONFLICT DO NOTHING
                            """, documentId, source, identity, externalId.isBlank() ? "SOURCE_URL" : "EXTERNAL_ID");
                    execute(connection, """
                            INSERT INTO policy_corpus.t_policy_version(id,document_id,normalized_sha256,parser_recipe,origin_capture_id,title,blocks)
                            VALUES(?,?,?,?,?,?,?::jsonb) ON CONFLICT DO NOTHING
                            """, versionId, documentId, parsed.contentHash(), parsed.recipe(), captureId, parsed.title(),
                            CorpusFiles.JSON.writeValueAsString(parsed.blocks()));
                    for (int i = 0; i < parsed.blocks().size(); i++) {
                        var block = parsed.blocks().get(i);
                        UUID chunkId = CorpusFiles.id(versionId + "\n" + i);
                        execute(connection, """
                                INSERT INTO policy_corpus.t_policy_chunk(id,version_id,ordinal,block_id,kind,location,text,embedding_text)
                                VALUES(?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                                """, chunkId, versionId, i, block.id(), block.kind(), block.location(), block.text(), embeddingText(parsed.title(), block.text()));
                        if (indexed) {
                            execute(connection, """
                                    INSERT INTO policy_corpus.t_policy_embedding(chunk_id,version_id,profile_id,dimensions,embedding)
                                    VALUES(?,?,?,?,?::vector) ON CONFLICT DO NOTHING
                                    """, chunkId, versionId, profile.id(), profile.dimensions(), vectorLiteral(vectors.get(i), profile.dimensions()));
                        }
                    }
                }
                execute(connection, """
                        INSERT INTO policy_corpus.t_source_capture(id,source_id,batch_id,url,observed_at,dataset_root,manifest_entry,entry_hash,status,version_id,error_message)
                        VALUES(?,?,?,?,?,?,?::jsonb,?,?,?,?)
                        ON CONFLICT(id) DO UPDATE SET
                        status=CASE WHEN policy_corpus.t_source_capture.status='INDEXED' THEN 'INDEXED' ELSE EXCLUDED.status END,
                        version_id=COALESCE(EXCLUDED.version_id,policy_corpus.t_source_capture.version_id),
                        error_message=EXCLUDED.error_message
                        """, captureId, source, batch, url, observed, datasetRoot, payload, hash, state, versionId, error);
                if (indexed) {
                    execute(connection, """
                            INSERT INTO policy_corpus.t_document_index(document_id,profile_id,version_id,capture_id,observed_at)
                            VALUES(?,?,?,?,?) ON CONFLICT(document_id,profile_id) DO UPDATE SET
                            version_id=EXCLUDED.version_id,capture_id=EXCLUDED.capture_id,observed_at=EXCLUDED.observed_at
                            WHERE policy_corpus.t_document_index.observed_at < EXCLUDED.observed_at
                            """, documentId, profile.id(), versionId, captureId, observed);
                }
                connection.commit();
                return captureId;
            } catch (SQLException | RuntimeException | IOException e) { connection.rollback(); throw e; }
        }
    }

    public List<Document> search(Profile profile, float[] query, int topK, double threshold) throws SQLException {
        String vector = vectorLiteral(query, profile.dimensions());
        try (var connection = connections.open()) {
            verifyProfile(connection, profile);
            try (var statement = connection.prepareStatement("""
                    SELECT c.id,c.version_id,c.text,c.location,v.title,i.document_id,s.id AS capture_id,
                           COALESCE(s.manifest_entry->>'final_url',s.url) AS url,
                           s.manifest_entry->>'raw_path' AS raw_path,s.manifest_entry->>'raw_sha256' AS raw_sha256,
                           s.manifest_entry->>'published_at_raw' AS published_at,
                           1-(e.embedding <=> ?::vector) AS score
                    FROM policy_corpus.t_document_index i
                    JOIN policy_corpus.t_policy_version v ON v.id=i.version_id
                    JOIN policy_corpus.t_policy_chunk c ON c.version_id=i.version_id
                    JOIN policy_corpus.t_policy_embedding e ON e.chunk_id=c.id AND e.profile_id=i.profile_id
                    JOIN policy_corpus.t_source_capture s ON s.id=v.origin_capture_id
                    WHERE i.profile_id=? AND 1-(e.embedding <=> ?::vector) >= ?
                    ORDER BY e.embedding <=> ?::vector,c.id LIMIT ?
                    """)) {
                statement.setString(1, vector); statement.setString(2, profile.id()); statement.setString(3, vector);
                statement.setDouble(4, threshold); statement.setString(5, vector); statement.setInt(6, topK);
                List<Document> documents = new ArrayList<>();
                try (var result = statement.executeQuery()) {
                    while (result.next()) {
                        var metadata = new LinkedHashMap<String, Object>();
                        metadata.put("version_id", result.getString("version_id")); metadata.put("location", result.getString("location"));
                        metadata.put("title", result.getString("title")); metadata.put("document_id", result.getString("document_id"));
                        metadata.put("source_url", result.getString("url")); metadata.put("profile_id", profile.id());
                        metadata.put("capture_id", result.getString("capture_id"));
                        metadata.put("raw_path", result.getString("raw_path")); metadata.put("raw_sha256", result.getString("raw_sha256"));
                        metadata.put("published_at", java.util.Objects.toString(result.getString("published_at"), ""));
                        metadata.put("validity_status", "UNKNOWN"); metadata.put("score", result.getDouble("score"));
                        documents.add(Document.builder().id(result.getString("id")).text(result.getString("text")).metadata(metadata).build());
                    }
                }
                return documents;
            }
        }
    }

    public List<Document> searchKeywords(Profile profile, String[] terms, int limit) throws SQLException {
        if (terms.length == 0) return List.of();
        try (var connection = connections.open(); var statement = connection.prepareStatement("""
                SELECT c.id,c.version_id,c.text,c.location,v.title,i.document_id,s.id AS capture_id,
                       COALESCE(s.manifest_entry->>'final_url',s.url) AS url,
                       s.manifest_entry->>'raw_path' AS raw_path,s.manifest_entry->>'raw_sha256' AS raw_sha256,
                       s.manifest_entry->>'published_at_raw' AS published_at,
                       (SELECT count(*) FROM unnest(?::text[]) term WHERE strpos(lower(c.text),lower(term))>0) AS hits
                FROM policy_corpus.t_document_index i
                JOIN policy_corpus.t_policy_version v ON v.id=i.version_id
                JOIN policy_corpus.t_policy_chunk c ON c.version_id=i.version_id
                JOIN policy_corpus.t_source_capture s ON s.id=v.origin_capture_id
                WHERE i.profile_id=?
                ORDER BY hits DESC,c.id LIMIT ?
                """)) {
            statement.setArray(1, connection.createArrayOf("text", terms));
            statement.setString(2, profile.id()); statement.setInt(3, limit);
            List<Document> documents = new ArrayList<>();
            try (var result = statement.executeQuery()) {
                while (result.next()) if (result.getInt("hits") > 0) documents.add(evidenceDocument(result, profile));
            }
            return documents;
        }
    }

    public List<Document> expandSections(Profile profile, List<Document> ranked, int maximum) throws SQLException {
        var expanded = new LinkedHashMap<String, Document>();
        ranked.forEach(document -> expanded.put(document.getId(), document));
        try (var connection = connections.open(); var statement = connection.prepareStatement("""
                SELECT c.id,c.version_id,c.text,c.location,v.title,i.document_id,s.id AS capture_id,
                       COALESCE(s.manifest_entry->>'final_url',s.url) AS url,
                       s.manifest_entry->>'raw_path' AS raw_path,s.manifest_entry->>'raw_sha256' AS raw_sha256,
                       s.manifest_entry->>'published_at_raw' AS published_at
                FROM policy_corpus.t_document_index i
                JOIN policy_corpus.t_policy_version v ON v.id=i.version_id
                JOIN policy_corpus.t_source_capture s ON s.id=v.origin_capture_id
                JOIN policy_corpus.t_policy_chunk seed ON seed.version_id=i.version_id AND seed.id=?
                JOIN policy_corpus.t_policy_chunk c ON c.version_id=seed.version_id
                WHERE i.profile_id=? AND c.ordinal>=COALESCE(
                    (SELECT max(h.ordinal) FROM policy_corpus.t_policy_chunk h WHERE h.version_id=seed.version_id
                     AND h.ordinal<=seed.ordinal AND h.text ~ '^第[一二三四五六七八九十百0-9]+条'),seed.ordinal)
                  AND c.ordinal<COALESCE(
                    (SELECT min(h.ordinal) FROM policy_corpus.t_policy_chunk h WHERE h.version_id=seed.version_id
                     AND h.ordinal>seed.ordinal AND h.text ~ '^第[一二三四五六七八九十百0-9]+条'),seed.ordinal+1)
                ORDER BY c.ordinal LIMIT 12
                """)) {
            for (Document document : ranked) {
                statement.setObject(1, UUID.fromString(document.getId())); statement.setString(2, profile.id());
                try (var result = statement.executeQuery()) {
                    while (result.next() && expanded.size() < maximum) {
                        Document sibling = evidenceDocument(result, profile);
                        expanded.putIfAbsent(sibling.getId(), sibling);
                    }
                }
            }
        }
        return List.copyOf(expanded.values());
    }

    private static Document evidenceDocument(java.sql.ResultSet result, Profile profile) throws SQLException {
        var metadata = new LinkedHashMap<String, Object>();
        for (String field : List.of("version_id", "location", "title", "document_id", "capture_id", "raw_path", "raw_sha256"))
            metadata.put(field, result.getString(field));
        metadata.put("source_url", result.getString("url")); metadata.put("profile_id", profile.id());
        metadata.put("published_at", java.util.Objects.toString(result.getString("published_at"), ""));
        metadata.put("validity_status", "UNKNOWN");
        return Document.builder().id(result.getString("id")).text(result.getString("text")).metadata(metadata).build();
    }

    public static String embeddingText(String title, String text) { return title + "\n" + text; }

    public static String vectorLiteral(float[] vector, int dimensions) {
        if (vector == null || vector.length != dimensions) throw new IllegalArgumentException("模型向量维度与profile不一致");
        StringBuilder result = new StringBuilder("[");
        double norm = 0;
        for (float value : vector) {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("向量包含无效数值");
            norm += (double) value * value;
            if (result.length() > 1) result.append(',');
            result.append(value);
        }
        if (norm == 0) throw new IllegalArgumentException("零向量不可参与余弦检索");
        return result.append(']').toString();
    }

    private static void execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            statement.execute();
        }
    }
}
