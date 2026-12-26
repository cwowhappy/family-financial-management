-- F-001 用户表：注册登录的账号、口令的散列值和登录失败的锁定（设计 3.2 节）。
-- 用户名统一小写，大小写和格式由 CHECK 约束兜住；锁定的时间没锁定时为空。
CREATE TABLE users (
    id                          uuid         PRIMARY KEY,
    username                    varchar(32)  NOT NULL,
    password_hash               varchar(255) NOT NULL,
    nickname                    varchar(20)  NOT NULL,
    status                      text         NOT NULL,
    is_password_change_required boolean      NOT NULL,
    failed_login_count          integer      NOT NULL,
    locked_until                timestamptz,
    created_at                  timestamptz  NOT NULL,
    updated_at                  timestamptz  NOT NULL,
    CONSTRAINT ux_users_username UNIQUE (username),
    CONSTRAINT ck_users_username_format CHECK (username ~ '^[a-z][a-z0-9_]{2,31}$'),
    CONSTRAINT ck_users_username_lowercase CHECK (username = lower(username)),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'DELETED')),
    CONSTRAINT ck_users_failed_login_count CHECK (failed_login_count >= 0)
);
