CREATE TABLE policy_corpus.t_policy_attachment (
    id UUID PRIMARY KEY,
    source_id TEXT NOT NULL,
    parent_document_id UUID NOT NULL,
    parent_version_id UUID NOT NULL,
    attachment_url TEXT NOT NULL,
    anchor_text TEXT NOT NULL DEFAULT '',
    raw_path TEXT NOT NULL,
    raw_sha256 CHAR(64) NOT NULL CHECK (raw_sha256 ~ '^[0-9a-f]{64}$'),
    content_type TEXT NOT NULL DEFAULT '',
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    observed_at TIMESTAMPTZ NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('PENDING', 'PARSED', 'INDEXED', 'NEEDS_EXTERNAL_PARSE', 'REJECTED', 'FAILED')),
    parser_recipe TEXT,
    mime_type TEXT,
    document_id UUID REFERENCES policy_corpus.t_policy_document(id),
    version_id UUID REFERENCES policy_corpus.t_policy_version(id),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(metadata) = 'object'),
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_policy_attachment_parent_url UNIQUE (parent_version_id, attachment_url),
    FOREIGN KEY (parent_version_id, parent_document_id)
        REFERENCES policy_corpus.t_policy_version(id, document_id)
);

CREATE INDEX idx_policy_attachment_parent
    ON policy_corpus.t_policy_attachment (parent_version_id, status);

CREATE INDEX idx_policy_attachment_document
    ON policy_corpus.t_policy_attachment (document_id, version_id);

COMMENT ON TABLE policy_corpus.t_policy_attachment IS '父政策版本引用的附件关联；附件独立成文档，检索资格受父版本发布指针约束';
