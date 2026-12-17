-- 元数据快照：同一文档每次采集观察登记一份不可变元数据，发布指针指向当前生效快照。
CREATE TABLE policy_corpus.t_policy_metadata_snapshot (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES policy_corpus.t_policy_document(id),
    source_id TEXT NOT NULL,
    metadata_sha256 CHAR(64) NOT NULL CHECK (metadata_sha256 ~ '^[0-9a-f]{64}$'),
    document_no TEXT NOT NULL DEFAULT '',
    issuing_organs JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(issuing_organs) = 'array'),
    region TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT '',
    written_date DATE,
    publish_date DATE,
    implementation_date DATE,
    abolition_date DATE,
    validity_status TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK (validity_status IN ('UNKNOWN', 'VALID', 'INVALID')),
    validity_raw TEXT NOT NULL DEFAULT '',
    origin_capture_id UUID REFERENCES policy_corpus.t_source_capture(id),
    origin_observed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (document_id, metadata_sha256)
);

COMMENT ON TABLE policy_corpus.t_policy_metadata_snapshot
    IS '按采集观察登记的不可变元数据快照；t_document_index.metadata_id 指向当前生效快照';

ALTER TABLE policy_corpus.t_document_index
    ADD COLUMN metadata_id UUID REFERENCES policy_corpus.t_policy_metadata_snapshot(id);

-- 回填：用规范化文本的 SHA-256（字段以 chr(31) 分隔、机关数组元素以 chr(30) 连接）与 Java 侧保持一致。
INSERT INTO policy_corpus.t_policy_metadata_snapshot
    (id, document_id, source_id, metadata_sha256, document_no, issuing_organs, region, category,
     written_date, publish_date, implementation_date, abolition_date, validity_status, validity_raw,
     origin_capture_id, origin_observed_at)
SELECT gen_random_uuid(), d.id, d.source_id,
       encode(sha256(convert_to(concat_ws(chr(31),
           v.document_no,
           COALESCE((SELECT string_agg(o.organ, chr(30) ORDER BY o.ord)
                     FROM jsonb_array_elements_text(v.issuing_organs) WITH ORDINALITY AS o(organ, ord)), ''),
           v.region, v.category,
           COALESCE(v.written_date::text, ''), COALESCE(v.publish_date::text, ''),
           COALESCE(v.implementation_date::text, ''), COALESCE(v.abolition_date::text, ''),
           v.validity_status, v.validity_raw), 'UTF8')), 'hex'),
       v.document_no, v.issuing_organs, v.region, v.category,
       v.written_date, v.publish_date, v.implementation_date, v.abolition_date,
       v.validity_status, v.validity_raw, i.capture_id, i.observed_at
FROM policy_corpus.t_document_index i
JOIN policy_corpus.t_policy_version v ON v.id = i.version_id
JOIN policy_corpus.t_policy_document d ON d.id = i.document_id
ON CONFLICT (document_id, metadata_sha256) DO NOTHING;

UPDATE policy_corpus.t_document_index i
SET metadata_id = m.id
FROM policy_corpus.t_policy_version v
JOIN policy_corpus.t_policy_metadata_snapshot m
  ON m.document_id = v.document_id
 AND m.metadata_sha256 = encode(sha256(convert_to(concat_ws(chr(31),
       v.document_no,
       COALESCE((SELECT string_agg(o.organ, chr(30) ORDER BY o.ord)
                 FROM jsonb_array_elements_text(v.issuing_organs) WITH ORDINALITY AS o(organ, ord)), ''),
       v.region, v.category,
       COALESCE(v.written_date::text, ''), COALESCE(v.publish_date::text, ''),
       COALESCE(v.implementation_date::text, ''), COALESCE(v.abolition_date::text, ''),
       v.validity_status, v.validity_raw), 'UTF8')), 'hex')
WHERE v.id = i.version_id;

ALTER TABLE policy_corpus.t_document_index
    ALTER COLUMN metadata_id SET NOT NULL;
