-- F-001 会话表：登录成功后发给用户的令牌的服务端记录，保存的是令牌的散列值（安全设计 3.1 节）。
-- 最近使用时间就是这张表的 updated_at（设计 3.2 节），接口里叫 lastUsedAt；撤销的时间没撤销时为空。
CREATE TABLE sessions (
    id           uuid         PRIMARY KEY,
    user_id      uuid         NOT NULL,
    token_hash   bytea        NOT NULL,
    created_at   timestamptz  NOT NULL,
    last_used_at timestamptz  NOT NULL,
    expires_at   timestamptz  NOT NULL,
    revoked_at   timestamptz,
    ip_address   varchar(45),
    user_agent   varchar(255),
    CONSTRAINT fk_sessions_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ux_sessions_token_hash UNIQUE (token_hash)
);

-- 会话列表按用户查（设计 3.2 节的 ix_sessions_user_id）
CREATE INDEX ix_sessions_user_id ON sessions (user_id);

-- 清理按过期时间删（设计 3.2 节的 ix_sessions_expires_at）
CREATE INDEX ix_sessions_expires_at ON sessions (expires_at);
