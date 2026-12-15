ALTER TABLE policy_auth.t_user
    ADD COLUMN IF NOT EXISTS display_name VARCHAR(40),
    ADD COLUMN IF NOT EXISTS gender VARCHAR(8) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN IF NOT EXISTS avatar_key VARCHAR(255),
    ADD COLUMN IF NOT EXISTS role VARCHAR(16) NOT NULL DEFAULT 'USER',
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp();

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_policy_user_gender') THEN
        ALTER TABLE policy_auth.t_user ADD CONSTRAINT ck_policy_user_gender
            CHECK (gender IN ('UNKNOWN', 'MALE', 'FEMALE'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_policy_user_role') THEN
        ALTER TABLE policy_auth.t_user ADD CONSTRAINT ck_policy_user_role
            CHECK (role IN ('USER', 'ADMIN'));
    END IF;
END $$;
