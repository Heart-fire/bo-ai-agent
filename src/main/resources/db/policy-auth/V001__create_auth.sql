CREATE SCHEMA IF NOT EXISTS policy_auth;

CREATE TABLE IF NOT EXISTS policy_auth.t_user (
    id UUID PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    username_norm VARCHAR(64) NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

COMMENT ON TABLE policy_auth.t_user IS '政策助手账号；用户名不区分大小写唯一';
