-- F-006 建微信授权状态表 wechat_auth_states（决策 07，设计 3.2 节）：state 只存 SHA-256 的散列（不存原值）、
-- 10 分钟过期，回调时凭散列找行、单语句原子消费（重复回调拿 0 行按失败重定向），过期的行由决策 14 的
-- 凌晨任务清理。编号是控制者的裁决：计划与设计 3.1 节写的 V0023 已被 Task 3 放宽审计动作的迁移用掉，
-- 本迁移顺延为 V0024（FamiliesMigrationTest 要求正式目录的版本连续、没有空洞）。
CREATE TABLE wechat_auth_states (
    id          uuid         PRIMARY KEY,
    user_id     uuid         NOT NULL,
    state_hash  bytea        NOT NULL,
    expires_at  timestamptz  NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_wechat_auth_states_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ux_wechat_auth_states_state_hash UNIQUE (state_hash)
);

-- 清理按过期时间删（决策 14）
CREATE INDEX ix_wechat_auth_states_expires_at ON wechat_auth_states (expires_at);
-- 外键的列要有覆盖它的索引（数据库规范 6.1 第 1 条；写死清单测试的 foreignKeyColumnsAreIndexed 会查）
CREATE INDEX ix_wechat_auth_states_user_id ON wechat_auth_states (user_id);
