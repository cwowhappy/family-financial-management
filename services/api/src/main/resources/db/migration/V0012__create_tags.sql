-- F-003 标签表：账本里的标签（FS-SET-02 第 8 步，设计 3.2 节）。
-- 同一账本内不重名（ux_tags_ledger_id_name，验收 27），它同时给外键 fk_tags_ledger_id 当索引（数据库规范 6.1），
-- 按账本查标签走它。没有 status、没有 deleted_at：标签没有状态，删除是物理删除（决策 10）。
CREATE TABLE tags (
    id          uuid         PRIMARY KEY,
    ledger_id   uuid         NOT NULL,
    name        varchar(20)  NOT NULL,
    created_by  uuid,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_tags_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    CONSTRAINT fk_tags_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ux_tags_ledger_id_name UNIQUE (ledger_id, name)
);

-- 按创建人查（设计 3.2 节的 ix_tags_created_by；created_by 可空）
CREATE INDEX ix_tags_created_by ON tags (created_by);
