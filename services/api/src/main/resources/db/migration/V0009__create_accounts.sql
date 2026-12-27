-- F-002 资金账户表：账本里的资金账户（FS-ACT-01，设计 3.2 节）。
-- 交易用复合外键 (account_id, ledger_id) 引用它（数据库规范 3.3），所以 id 和 ledger_id 一起唯一；
-- 同一账本内不重名（含已归档的，验收 1）；信用卡的四个条款由 CHECK 约束兜底（设计 3.2 节）。
CREATE TABLE accounts (
    id                 uuid          PRIMARY KEY,
    ledger_id          uuid          NOT NULL,
    name               varchar(20)   NOT NULL,
    type               text          NOT NULL,
    currency_code      varchar(3)    NOT NULL,
    icon               varchar(64)   NOT NULL,
    opening_balance    numeric(19,4) NOT NULL,
    opening_date       date          NOT NULL,
    credit_limit       numeric(19,4),
    statement_day      smallint,
    due_day            smallint,
    min_payment_ratio  numeric(9,6),
    status             text          NOT NULL,
    sort_order         integer       NOT NULL,
    created_by         uuid,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    -- 复合外键的引用目标：id 和 ledger_id 一起唯一，交易 (account_id, ledger_id) 引用它
    CONSTRAINT ux_accounts_id_ledger_id UNIQUE (id, ledger_id),
    CONSTRAINT fk_accounts_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    CONSTRAINT fk_accounts_currency_code FOREIGN KEY (currency_code) REFERENCES currencies (code),
    CONSTRAINT fk_accounts_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ux_accounts_ledger_id_name UNIQUE (ledger_id, name),
    CONSTRAINT ck_accounts_type CHECK (type IN ('CASH', 'DEBIT_CARD', 'THIRD_PARTY', 'STORED_VALUE', 'CREDIT_CARD')),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_accounts_credit_terms CHECK (
        (type = 'CREDIT_CARD' AND credit_limit IS NOT NULL AND statement_day IS NOT NULL
            AND due_day IS NOT NULL AND min_payment_ratio IS NOT NULL)
        OR (type <> 'CREDIT_CARD' AND credit_limit IS NULL AND statement_day IS NULL
            AND due_day IS NULL AND min_payment_ratio IS NULL)),
    CONSTRAINT ck_accounts_credit_limit CHECK (credit_limit > 0),
    CONSTRAINT ck_accounts_statement_day CHECK (statement_day BETWEEN 1 AND 28),
    CONSTRAINT ck_accounts_due_day CHECK (due_day BETWEEN 1 AND 28),
    CONSTRAINT ck_accounts_min_payment_ratio CHECK (min_payment_ratio > 0 AND min_payment_ratio <= 1)
);

-- 按账本查账户（设计 3.2 节的 ix_accounts_ledger_id）
CREATE INDEX ix_accounts_ledger_id ON accounts (ledger_id);

-- 币种的外键列要有索引（数据库规范 6.1；设计 3.2 节没有单列，照 ledgers 的先例补上）
CREATE INDEX ix_accounts_currency_code ON accounts (currency_code);

-- 按创建人查（设计 3.2 节的 ix_accounts_created_by；系统生成的示例账本为空）
CREATE INDEX ix_accounts_created_by ON accounts (created_by);
