CREATE SCHEMA IF NOT EXISTS policy_chat;

CREATE TABLE IF NOT EXISTS policy_chat.t_conversation (
    user_id UUID NOT NULL,
    id VARCHAR(128) NOT NULL,
    title TEXT NOT NULL,
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('qa', 'research', 'writing')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (user_id, id)
);
CREATE INDEX IF NOT EXISTS idx_chat_conversation_recent
    ON policy_chat.t_conversation(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS policy_chat.t_message (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    mode VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    sources JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(sources) = 'array'),
    ordinal INTEGER NOT NULL CHECK (ordinal >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (user_id, conversation_id, ordinal)
);
CREATE INDEX IF NOT EXISTS idx_chat_message_conversation
    ON policy_chat.t_message(user_id, conversation_id, ordinal);

CREATE TABLE IF NOT EXISTS policy_chat.t_favorite (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    message_id UUID NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    question TEXT NOT NULL,
    answer TEXT NOT NULL,
    sources JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(sources) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (user_id, message_id)
);
CREATE INDEX IF NOT EXISTS idx_chat_favorite_user
    ON policy_chat.t_favorite(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS policy_chat.t_feedback (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    message_id UUID NOT NULL,
    conversation_id VARCHAR(128) NOT NULL,
    rating SMALLINT NOT NULL CHECK (rating IN (-1, 1)),
    comment VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (user_id, message_id)
);
CREATE INDEX IF NOT EXISTS idx_chat_feedback_user
    ON policy_chat.t_feedback(user_id, updated_at DESC);

COMMENT ON TABLE policy_chat.t_conversation IS '登录账号会话历史（按 user_id 隔离）';
COMMENT ON TABLE policy_chat.t_message IS '会话消息（用户/助手，含模式、引用来源快照）';
COMMENT ON TABLE policy_chat.t_favorite IS '收藏回答快照（问题/回答/引用）';
COMMENT ON TABLE policy_chat.t_feedback IS '回答反馈（有用/无用与可选说明）';
