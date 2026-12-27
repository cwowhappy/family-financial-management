-- F-002 幂等键表：记一笔和转账的幂等（决策 05、06，设计 3.2 节）。
-- 键的行和业务写入在同一个事务里提交或回滚（设计 1.4 节）：业务失败时键一起回滚，同一个键可以重试；
-- 同一用户的键唯一，重复的插入由 INSERT … ON CONFLICT DO NOTHING 兜住，不靠应用层“先查再插”（数据库规范 6.4）；
-- 唯一约束 (user_id, idempotency_key) 同时给外键 fk_idempotency_keys_user_id 当索引（数据库规范 6.1）。
CREATE TABLE idempotency_keys (
    id                  uuid         PRIMARY KEY,
    user_id             uuid         NOT NULL,
    idempotency_key     varchar(64)  NOT NULL,
    request_fingerprint varchar(64)  NOT NULL,
    response_status     integer,
    response_body       jsonb,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    CONSTRAINT ux_idempotency_keys_user_id_key UNIQUE (user_id, idempotency_key),
    CONSTRAINT fk_idempotency_keys_user_id FOREIGN KEY (user_id) REFERENCES users (id)
);

-- 清除任务按创建时间找过期的键（设计 3.2 节的 ix_idempotency_keys_created_at；键保存 24 小时，接口设计第 6 章）
CREATE INDEX ix_idempotency_keys_created_at ON idempotency_keys (created_at);
