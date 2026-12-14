CREATE TABLE policy_corpus.t_policy_document (
    id UUID PRIMARY KEY,
    source_id TEXT NOT NULL,
    identity_key TEXT NOT NULL,
    identity_basis TEXT NOT NULL CHECK (identity_basis IN ('EXTERNAL_ID', 'SOURCE_URL')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (source_id, identity_key)
);

CREATE TABLE policy_corpus.t_policy_version (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES policy_corpus.t_policy_document(id),
    normalized_sha256 CHAR(64) NOT NULL CHECK (normalized_sha256 ~ '^[0-9a-f]{64}$'),
    parser_recipe TEXT NOT NULL,
    origin_capture_id UUID NOT NULL,
    title TEXT NOT NULL,
    blocks JSONB NOT NULL CHECK (jsonb_typeof(blocks) = 'array'),
    validity_status TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK (validity_status = 'UNKNOWN'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (document_id, normalized_sha256, parser_recipe),
    UNIQUE (id, document_id)
);

CREATE TABLE policy_corpus.t_source_capture (
    id UUID PRIMARY KEY,
    source_id TEXT NOT NULL,
    batch_id TEXT NOT NULL,
    url TEXT NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    dataset_root TEXT NOT NULL,
    manifest_entry JSONB NOT NULL,
    entry_hash CHAR(64) NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('FETCH_FAILED', 'DEFERRED', 'REJECTED', 'PARSED', 'INDEXED')),
    version_id UUID REFERENCES policy_corpus.t_policy_version(id),
    error_message TEXT,
    UNIQUE (source_id, batch_id, url, observed_at)
);
CREATE INDEX idx_capture_source_time ON policy_corpus.t_source_capture(source_id, observed_at DESC);
ALTER TABLE policy_corpus.t_policy_version ADD CONSTRAINT fk_version_origin
    FOREIGN KEY(origin_capture_id) REFERENCES policy_corpus.t_source_capture(id)
    DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE policy_corpus.t_policy_chunk (
    id UUID PRIMARY KEY,
    version_id UUID NOT NULL REFERENCES policy_corpus.t_policy_version(id),
    ordinal INTEGER NOT NULL CHECK (ordinal >= 0),
    block_id TEXT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('HEADING', 'PARAGRAPH', 'TABLE')),
    location TEXT NOT NULL,
    text TEXT NOT NULL CHECK (length(trim(text)) > 0),
    embedding_text TEXT NOT NULL,
    UNIQUE (version_id, ordinal),
    UNIQUE (id, version_id)
);

CREATE TABLE policy_corpus.t_embedding_profile (
    id TEXT PRIMARY KEY,
    provider TEXT NOT NULL,
    model TEXT NOT NULL,
    revision TEXT NOT NULL,
    dimensions INTEGER NOT NULL CHECK (dimensions BETWEEN 1 AND 2000),
    text_recipe TEXT NOT NULL,
    UNIQUE (id, dimensions)
);

CREATE TABLE policy_corpus.t_policy_embedding (
    chunk_id UUID NOT NULL,
    version_id UUID NOT NULL,
    profile_id TEXT NOT NULL,
    dimensions INTEGER NOT NULL,
    embedding vector NOT NULL,
    PRIMARY KEY (chunk_id, profile_id),
    FOREIGN KEY (chunk_id, version_id) REFERENCES policy_corpus.t_policy_chunk(id, version_id),
    FOREIGN KEY (profile_id, dimensions) REFERENCES policy_corpus.t_embedding_profile(id, dimensions),
    CHECK (vector_dims(embedding) = dimensions AND vector_norm(embedding) > 0)
);
CREATE INDEX idx_embedding_profile_version ON policy_corpus.t_policy_embedding(profile_id, version_id);

CREATE TABLE policy_corpus.t_document_index (
    document_id UUID NOT NULL REFERENCES policy_corpus.t_policy_document(id),
    profile_id TEXT NOT NULL REFERENCES policy_corpus.t_embedding_profile(id),
    version_id UUID NOT NULL,
    capture_id UUID NOT NULL REFERENCES policy_corpus.t_source_capture(id),
    observed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (document_id, profile_id),
    FOREIGN KEY (version_id, document_id) REFERENCES policy_corpus.t_policy_version(id, document_id)
);

COMMENT ON TABLE policy_corpus.t_document_index IS '检索发布指针，不代表法律效力认定';
COMMENT ON TABLE policy_corpus.t_policy_version IS '归一化正文与处理配方版本，不自动合并转载和PDF';
COMMENT ON TABLE policy_corpus.t_source_capture IS '保留成功、失败和待解析观察；原件存数据集目录';
