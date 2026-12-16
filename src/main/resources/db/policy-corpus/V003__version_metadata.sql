ALTER TABLE policy_corpus.t_policy_version
    ADD COLUMN document_no TEXT NOT NULL DEFAULT '',
    ADD COLUMN issuing_organs JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(issuing_organs) = 'array'),
    ADD COLUMN region TEXT NOT NULL DEFAULT '',
    ADD COLUMN category TEXT NOT NULL DEFAULT '',
    ADD COLUMN written_date DATE,
    ADD COLUMN publish_date DATE,
    ADD COLUMN implementation_date DATE,
    ADD COLUMN abolition_date DATE,
    ADD COLUMN validity_raw TEXT NOT NULL DEFAULT '';

ALTER TABLE policy_corpus.t_policy_version
    DROP CONSTRAINT t_policy_version_validity_status_check;
ALTER TABLE policy_corpus.t_policy_version
    ADD CONSTRAINT t_policy_version_validity_status_check
    CHECK (validity_status IN ('UNKNOWN', 'VALID', 'INVALID'));

COMMENT ON COLUMN policy_corpus.t_policy_version.validity_status IS
    '来源清单标注的效力类别（VALID/INVALID/UNKNOWN），不是法律效力认定';
COMMENT ON COLUMN policy_corpus.t_policy_version.validity_raw IS '来源页面有效性原始表述';

-- 从抓取清单回填非附件 HTML 版本的元数据；旧版清单没有这些字段时保持默认 UNKNOWN。
UPDATE policy_corpus.t_policy_version v
SET document_no = COALESCE(e.manifest_entry->>'document_no', ''),
    issuing_organs = CASE WHEN jsonb_typeof(e.manifest_entry->'issuing_organs') = 'array'
                          THEN e.manifest_entry->'issuing_organs' ELSE '[]'::jsonb END,
    region = COALESCE(e.manifest_entry->>'region', ''),
    category = COALESCE(e.manifest_entry->>'category', ''),
    written_date = CASE WHEN e.manifest_entry->>'written_time' ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                        THEN (e.manifest_entry->>'written_time')::date END,
    publish_date = CASE WHEN e.manifest_entry->>'publish_time' ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                        THEN (e.manifest_entry->>'publish_time')::date END,
    implementation_date = CASE WHEN e.manifest_entry->>'implementation_date' ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                               THEN (e.manifest_entry->>'implementation_date')::date END,
    abolition_date = CASE WHEN e.manifest_entry->>'abolition_date' ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                          THEN (e.manifest_entry->>'abolition_date')::date END,
    validity_status = CASE WHEN e.manifest_entry->>'validity_status' IN ('VALID', 'INVALID')
                           THEN e.manifest_entry->>'validity_status' ELSE 'UNKNOWN' END,
    validity_raw = COALESCE(e.manifest_entry->>'validity_raw', '')
FROM policy_corpus.t_source_capture e
WHERE e.id = v.origin_capture_id
  AND jsonb_exists(e.manifest_entry, 'validity_status')
  AND EXISTS (
      SELECT 1 FROM policy_corpus.t_policy_document d
      WHERE d.id = v.document_id AND d.identity_key NOT LIKE 'attachment:%');

-- 附件版本继承父版本的地区、机关、日期与效力，但不继承父文号（附件可能有独立文号体系）。
UPDATE policy_corpus.t_policy_version v
SET region = p.region,
    issuing_organs = p.issuing_organs,
    category = p.category,
    written_date = p.written_date,
    publish_date = p.publish_date,
    implementation_date = p.implementation_date,
    abolition_date = p.abolition_date,
    validity_status = p.validity_status,
    validity_raw = p.validity_raw
FROM policy_corpus.t_policy_attachment a
JOIN policy_corpus.t_policy_version p ON p.id = a.parent_version_id
WHERE a.version_id = v.id;
