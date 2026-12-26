-- F-001 账本相关的三张表：账本、账本启用的币种、用户当前选中的账本（设计 3.2 节）。
-- 带条件的两个唯一索引：每个用户最多一个正常的个人账本、每个家庭最多一个正常的家庭账本（BR-02）；
-- 归属和类型的一致性由 CHECK 约束兜底（LGR-D11）。家庭账本的归属家庭到 F-004 建了 families 之后补外键。
CREATE TABLE ledgers (
    id            uuid         PRIMARY KEY,
    type          text         NOT NULL,
    name          varchar(20)  NOT NULL,
    icon          varchar(64)  NOT NULL,
    base_currency varchar(3)   NOT NULL,
    status        text         NOT NULL,
    family_id     uuid,
    owner_user_id uuid,
    created_by    uuid,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    CONSTRAINT fk_ledgers_base_currency FOREIGN KEY (base_currency) REFERENCES currencies (code),
    CONSTRAINT fk_ledgers_owner_user_id FOREIGN KEY (owner_user_id) REFERENCES users (id),
    CONSTRAINT fk_ledgers_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_ledgers_type CHECK (type IN ('PERSONAL', 'FAMILY', 'SAMPLE')),
    CONSTRAINT ck_ledgers_status CHECK (status IN ('ACTIVE', 'DELETED')),
    CONSTRAINT ck_ledgers_owner_or_family CHECK (
        (type = 'FAMILY' AND family_id IS NOT NULL AND owner_user_id IS NULL)
        OR (type <> 'FAMILY' AND family_id IS NULL AND owner_user_id IS NOT NULL))
);

-- 按本位币查（设计 3.2 节的 ix_ledgers_base_currency）
CREATE INDEX ix_ledgers_base_currency ON ledgers (base_currency);

-- 个人账本按归属用户查（设计 3.2 节的 ix_ledgers_owner_user_id）
CREATE INDEX ix_ledgers_owner_user_id ON ledgers (owner_user_id);

-- 按创建人查（设计 3.2 节的 ix_ledgers_created_by）
CREATE INDEX ix_ledgers_created_by ON ledgers (created_by);

-- 每个用户最多一个正常的个人账本（BR-02；设计 3.2 节）
CREATE UNIQUE INDEX ux_ledgers_owner_user_id_active ON ledgers (owner_user_id)
    WHERE type = 'PERSONAL' AND status = 'ACTIVE';

-- 每个家庭最多一个正常的家庭账本（BR-02；设计 3.2 节）
CREATE UNIQUE INDEX ux_ledgers_family_id_active ON ledgers (family_id)
    WHERE type = 'FAMILY' AND status = 'ACTIVE';

-- 账本启用的币种：账本的从表，随账本一起创建和保存，不单独记创建人（数据模型 3.7 节）
CREATE TABLE ledger_currencies (
    id            uuid         PRIMARY KEY,
    ledger_id     uuid         NOT NULL,
    currency_code varchar(3)   NOT NULL,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    CONSTRAINT fk_ledger_currencies_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    CONSTRAINT fk_ledger_currencies_currency_code FOREIGN KEY (currency_code) REFERENCES currencies (code),
    -- 这个唯一约束同时覆盖了 ledger_id 这个外键（设计 3.2 节），不再单独建索引
    CONSTRAINT ux_ledger_currencies_ledger_id_currency_code UNIQUE (ledger_id, currency_code)
);

-- 启用的币种按币种查（设计 3.2 节的 ix_ledger_currencies_currency_code）
CREATE INDEX ix_ledger_currencies_currency_code ON ledger_currencies (currency_code);

-- 用户当前选中的账本：每个用户一行（决策 05；设计 3.2 节）。实体随 Task 9 加，这里只建表
CREATE TABLE ledger_selections (
    id         uuid         PRIMARY KEY,
    user_id    uuid         NOT NULL,
    ledger_id  uuid         NOT NULL,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT fk_ledger_selections_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_ledger_selections_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    -- 每个用户一行，这个唯一约束同时覆盖了 user_id 这个外键（设计 3.2 节）
    CONSTRAINT ux_ledger_selections_user_id UNIQUE (user_id)
);

-- 按账本查选它的用户（设计 3.2 节的 ix_ledger_selections_ledger_id）
CREATE INDEX ix_ledger_selections_ledger_id ON ledger_selections (ledger_id);
