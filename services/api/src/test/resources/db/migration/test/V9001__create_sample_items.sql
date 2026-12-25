-- 只在测试里用：验证迁移、JPA 的映射和仓储这条链路。
CREATE TABLE sample_items (
    id          uuid         PRIMARY KEY,
    name        varchar(100) NOT NULL,
    status      text         NOT NULL,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT ck_sample_items_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);
