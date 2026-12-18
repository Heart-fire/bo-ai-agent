package io.github.heartfire.policytong.crawler.manifest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 采集清单数据库存储：批次汇总 + 逐条清单（含 change_type 与完整 manifest 条目 JSON）。 */
@Repository
public class CaptureManifestRepository {
    public record EntryRow(String externalId, String url, String title, String documentNo, LocalDate publishTime,
                           String contentMd5, String changeType, List<String> changedFields, String entryJson) { }

    public record BatchRow(String sourceId, String batchId, String siteCode, int targetLimit, int total,
                           int success, int failed, int skipped, int attachmentCount,
                           int newCount, int changedCount, int unchangedCount, String status,
                           String generatedAt) { }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public CaptureManifestRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** 幂等写入批次清单：先清理该批次旧条目再写入，便于续跑/重跑覆盖。 */
    @Transactional
    public void replaceManifest(BatchRow batch, List<EntryRow> entries) {
        jdbc.update("DELETE FROM policy_crawl.t_capture_manifest_entry WHERE source_id=? AND batch_id=?",
                batch.sourceId(), batch.batchId());
        jdbc.update("""
                INSERT INTO policy_crawl.t_capture_manifest
                  (source_id,batch_id,site_code,schema_version,target_limit,total,success,failed,skipped,
                   attachment_count,new_count,changed_count,unchanged_count,status,generated_at)
                VALUES(?,?,?,'2.0',?,?,?,?,?,?,?,?,?,?,?::timestamptz)
                ON CONFLICT (source_id,batch_id) DO UPDATE SET
                  site_code=EXCLUDED.site_code,target_limit=EXCLUDED.target_limit,total=EXCLUDED.total,
                  success=EXCLUDED.success,failed=EXCLUDED.failed,skipped=EXCLUDED.skipped,
                  attachment_count=EXCLUDED.attachment_count,new_count=EXCLUDED.new_count,
                  changed_count=EXCLUDED.changed_count,unchanged_count=EXCLUDED.unchanged_count,
                  status=EXCLUDED.status,generated_at=EXCLUDED.generated_at,updated_at=clock_timestamp()
                """, batch.sourceId(), batch.batchId(), batch.siteCode(), batch.targetLimit(), batch.total(),
                batch.success(), batch.failed(), batch.skipped(), batch.attachmentCount(),
                batch.newCount(), batch.changedCount(), batch.unchangedCount(), batch.status(), batch.generatedAt());
        List<Object[]> args = new ArrayList<>();
        for (EntryRow entry : entries) {
            String changedFields;
            try {
                changedFields = mapper.writeValueAsString(entry.changedFields() == null ? List.of() : entry.changedFields());
            } catch (Exception e) {
                changedFields = "[]";
            }
            args.add(new Object[]{batch.sourceId(), batch.batchId(), batch.siteCode(), entry.externalId(),
                    entry.url(), entry.title(), entry.documentNo(),
                    entry.publishTime() == null ? null : Date.valueOf(entry.publishTime()),
                    entry.contentMd5(), entry.changeType(), changedFields, entry.entryJson()});
        }
        if (!args.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO policy_crawl.t_capture_manifest_entry
                      (source_id,batch_id,site_code,external_id,url,title,document_no,publish_time,
                       content_md5,change_type,changed_fields,entry_json)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb)
                    ON CONFLICT (source_id,batch_id,url) DO UPDATE SET
                      external_id=EXCLUDED.external_id,title=EXCLUDED.title,document_no=EXCLUDED.document_no,
                      publish_time=EXCLUDED.publish_time,content_md5=EXCLUDED.content_md5,
                      change_type=EXCLUDED.change_type,changed_fields=EXCLUDED.changed_fields,
                      entry_json=EXCLUDED.entry_json
                    """, args);
        }
    }

    /** 返回批次清单（含完整 manifest 条目），无记录时返回空列表。 */
    public List<Map<String, Object>> entries(String sourceId, String batchId) {
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT external_id,url,title,document_no,publish_time,content_md5,change_type,changed_fields,entry_json::text AS entry_json
                FROM policy_crawl.t_capture_manifest_entry
                WHERE source_id=? AND batch_id=? ORDER BY id
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("externalId", rs.getString("external_id"));
            row.put("url", rs.getString("url"));
            row.put("title", rs.getString("title"));
            row.put("documentNo", rs.getString("document_no"));
            Date publish = rs.getDate("publish_time");
            row.put("publishTime", publish == null ? null : publish.toLocalDate().toString());
            row.put("contentMd5", rs.getString("content_md5"));
            row.put("changeType", rs.getString("change_type"));
            row.put("changedFields", parseArray(rs.getString("changed_fields")));
            row.put("entry", parseObject(rs.getString("entry_json")));
            return row;
        }, sourceId, batchId);
        return rows;
    }

    public boolean hasManifest(String sourceId, String batchId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM policy_crawl.t_capture_manifest_entry WHERE source_id=? AND batch_id=?",
                Integer.class, sourceId, batchId);
        return count != null && count > 0;
    }

    private JsonNode parseObject(String json) {
        try { return mapper.readTree(json); } catch (Exception e) { return mapper.createObjectNode(); }
    }

    private JsonNode parseArray(String json) {
        try { return mapper.readTree(json == null ? "[]" : json); } catch (Exception e) { return mapper.createArrayNode(); }
    }
}
