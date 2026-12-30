-- F-006 建验证码表 verification_codes（决策 01，设计 3.2 节）：验证码只存每行随机盐的 HMAC-SHA256 散列，
-- 不存明文、也不存手机号本身（只有盲索引），这张表丢了也推不出任何号码；配额（60 秒一次、每天 10 条）
-- 靠数这张表的行。attempt_count 不加“不大于 5”的上限 CHECK：第 5 次失败由聚合把行作废，超过 5 的值
-- 只出现在并发加一竞争的瞬间，约束拦不住也拦不对（并发语义靠单语句更新）。
CREATE TABLE verification_codes (
    id                uuid         PRIMARY KEY,
    user_id           uuid         NOT NULL,
    purpose           text         NOT NULL,
    phone_blind_index text         NOT NULL,
    code_salt         bytea        NOT NULL,
    code_hash         bytea        NOT NULL,
    attempt_count     integer      NOT NULL,
    expires_at        timestamptz  NOT NULL,
    consumed_at       timestamptz,
    created_at        timestamptz  NOT NULL,
    updated_at        timestamptz  NOT NULL,
    CONSTRAINT fk_verification_codes_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_verification_codes_purpose CHECK (purpose IN ('BIND_PHONE', 'RESET_PASSWORD')),
    CONSTRAINT ck_verification_codes_attempt_count CHECK (attempt_count >= 0)
);

-- 发码的配额按“盲索引 + 发出时间”数；校验取最近一条可用的
CREATE INDEX ix_verification_codes_phone_blind_index ON verification_codes (phone_blind_index, created_at);
-- 每个用户每天 10 条按发起人数（外键的列要有覆盖它的索引，数据库规范 6.1 第 1 条）
CREATE INDEX ix_verification_codes_user_id ON verification_codes (user_id);
-- 清理按过期时间删（D14）
CREATE INDEX ix_verification_codes_expires_at ON verification_codes (expires_at);
