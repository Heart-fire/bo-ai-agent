CREATE TABLE IF NOT EXISTS policy_chat.t_favorite_collection (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    title TEXT NOT NULL,
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('qa', 'research', 'writing')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX IF NOT EXISTS idx_chat_favorite_collection_user
    ON policy_chat.t_favorite_collection(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS policy_chat.t_favorite_item (
    id UUID PRIMARY KEY,
    favorite_id UUID NOT NULL REFERENCES policy_chat.t_favorite_collection(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    message_id UUID,
    role VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    mode VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    sources JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(sources) = 'array'),
    ordinal INTEGER NOT NULL CHECK (ordinal >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (favorite_id, ordinal)
);
CREATE INDEX IF NOT EXISTS idx_chat_favorite_item_favorite
    ON policy_chat.t_favorite_item(favorite_id, ordinal);

DO $$
BEGIN
    IF to_regclass('policy_chat.t_favorite') IS NOT NULL THEN
        INSERT INTO policy_chat.t_favorite_collection(id,user_id,conversation_id,title,mode,created_at)
        SELECT id, user_id, conversation_id,
               LEFT(COALESCE(NULLIF(BTRIM(question), ''), answer), 40), 'qa', created_at
        FROM policy_chat.t_favorite
        ON CONFLICT (id) DO NOTHING;
        INSERT INTO policy_chat.t_favorite_item(id,favorite_id,user_id,message_id,role,mode,content,sources,ordinal,created_at)
        SELECT gen_random_uuid(), id, user_id, NULL, 'USER', 'qa', question, '[]'::jsonb, 0, created_at
        FROM policy_chat.t_favorite
        ON CONFLICT DO NOTHING;
        INSERT INTO policy_chat.t_favorite_item(id,favorite_id,user_id,message_id,role,mode,content,sources,ordinal,created_at)
        SELECT gen_random_uuid(), id, user_id, message_id, 'ASSISTANT', 'qa', answer, sources, 1, created_at
        FROM policy_chat.t_favorite
        ON CONFLICT DO NOTHING;
        DROP TABLE policy_chat.t_favorite;
    END IF;
END $$;

COMMENT ON TABLE policy_chat.t_favorite_collection IS '收藏集：用户在会话中多选消息后保存的一份收藏';
COMMENT ON TABLE policy_chat.t_favorite_item IS '收藏集内消息快照（保留角色、Markdown 内容与引用 sources）';
