CREATE TABLE IF NOT EXISTS policy_auth.t_auth_event (
    id BIGSERIAL PRIMARY KEY,
    event_type VARCHAR(32) NOT NULL
        CHECK (event_type IN ('REGISTER', 'LOGIN_SUCCESS', 'LOGIN_FAILED', 'LOGIN_BLOCKED', 'LOGOUT')),
    user_id UUID,
    username VARCHAR(64),
    ip VARCHAR(64) NOT NULL,
    detail VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX IF NOT EXISTS idx_auth_event_created_at ON policy_auth.t_auth_event(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_auth_event_user ON policy_auth.t_auth_event(user_id, created_at DESC);
COMMENT ON TABLE policy_auth.t_auth_event IS '账号认证审计事件：注册、登录成功/失败/限流、退出';
