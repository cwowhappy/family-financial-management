-- F-001 分类表：每个账本一套，创建账本时从预置的种子表复制（BR-09，设计 3.2 节）。
-- 父分类用复合外键引用同一个账本里的分类，不能跨账本（BR-08，数据库规范 3.3）；
-- 同一账本、同一类型、同一父分类下不重名（带 COALESCE 的唯一索引）；支出分类不能标被动收入（CHECK）。
CREATE TABLE categories (
    id                 uuid         PRIMARY KEY,
    ledger_id          uuid         NOT NULL,
    type               text         NOT NULL,
    parent_id          uuid,
    name               varchar(10)  NOT NULL,
    icon               varchar(64),
    is_passive_income  boolean      NOT NULL,
    is_principal_flow  boolean      NOT NULL,
    is_preset          boolean      NOT NULL,
    status             text         NOT NULL,
    sort_order         integer      NOT NULL,
    created_by         uuid,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    -- 复合外键的引用目标：id 和 ledger_id 一起唯一，父分类 (parent_id, ledger_id) 引用它
    CONSTRAINT ux_categories_id_ledger_id UNIQUE (id, ledger_id),
    CONSTRAINT fk_categories_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    CONSTRAINT fk_categories_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_categories_parent_id_ledger_id FOREIGN KEY (parent_id, ledger_id)
        REFERENCES categories (id, ledger_id),
    CONSTRAINT ck_categories_type CHECK (type IN ('INCOME', 'EXPENSE')),
    CONSTRAINT ck_categories_status CHECK (status IN ('ACTIVE', 'HIDDEN')),
    CONSTRAINT ck_categories_passive_income_type CHECK (NOT is_passive_income OR type = 'INCOME')
);

-- 按账本查分类（设计 3.2 节的 ix_categories_ledger_id）
CREATE INDEX ix_categories_ledger_id ON categories (ledger_id);

-- 按父分类查子分类，这个索引同时覆盖了复合外键 (parent_id, ledger_id)（设计 3.2 节的 ix_categories_parent_id_ledger_id）
CREATE INDEX ix_categories_parent_id_ledger_id ON categories (parent_id, ledger_id);

-- 按创建人查（设计 3.2 节的 ix_categories_created_by；复制预置分类时为空）
CREATE INDEX ix_categories_created_by ON categories (created_by);

-- 同一账本、同一类型、同一父分类下不重名（设计 3.2 节）：一级分类的 parent_id 为空，
-- 用 COALESCE 归到全零的标识上，让“一级同名”之间也互斥；一级分类下面再挂同名子分类不受影响
CREATE UNIQUE INDEX ux_categories_ledger_id_type_parent_id_name ON categories
    (ledger_id, type, COALESCE(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), name);
