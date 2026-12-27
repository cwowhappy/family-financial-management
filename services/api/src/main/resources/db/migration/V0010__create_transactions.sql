-- F-002 交易表：记一笔的收入、支出和现金账户之间的转账（FS-TXN-01、03，设计 3.2 节）。
-- 引用账户和分类都用复合外键 (引用列, ledger_id)（数据库规范 3.3），accounts、categories 上已有 UNIQUE (id, ledger_id) 作为引用目标；
-- 逻辑删除记删除人和删除时间（GR-18），两者同时为空或同时非空；转账和收支各自该有的列由 CHECK 兜底。
CREATE TABLE transactions (
    id               uuid           PRIMARY KEY,
    ledger_id        uuid           NOT NULL,
    type             text           NOT NULL,
    amount           numeric(19,4)  NOT NULL,
    currency_code    varchar(3)     NOT NULL,
    exchange_rate    numeric(24,10) NOT NULL,
    base_amount      numeric(19,2)  NOT NULL,
    principal_amount numeric(19,4),
    transaction_date date           NOT NULL,
    category_id      uuid,
    account_id       uuid           NOT NULL,
    to_account_id    uuid,
    note             varchar(200),
    source           text           NOT NULL,
    created_by       uuid,
    deleted_at       timestamptz,
    deleted_by       uuid,
    created_at       timestamptz    NOT NULL,
    updated_at       timestamptz    NOT NULL,
    -- 复合外键的引用目标：id 和 ledger_id 一起唯一，以后退款、报销、跨账本往来关联交易时用
    CONSTRAINT ux_transactions_id_ledger_id UNIQUE (id, ledger_id),
    CONSTRAINT fk_transactions_ledger_id FOREIGN KEY (ledger_id) REFERENCES ledgers (id),
    CONSTRAINT fk_transactions_currency_code FOREIGN KEY (currency_code) REFERENCES currencies (code),
    CONSTRAINT fk_transactions_account_ledger FOREIGN KEY (account_id, ledger_id)
        REFERENCES accounts (id, ledger_id),
    CONSTRAINT fk_transactions_to_account_ledger FOREIGN KEY (to_account_id, ledger_id)
        REFERENCES accounts (id, ledger_id),
    CONSTRAINT fk_transactions_category_ledger FOREIGN KEY (category_id, ledger_id)
        REFERENCES categories (id, ledger_id),
    CONSTRAINT fk_transactions_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_transactions_deleted_by FOREIGN KEY (deleted_by) REFERENCES users (id),
    CONSTRAINT ck_transactions_type CHECK (type IN ('INCOME', 'EXPENSE', 'TRANSFER')),
    CONSTRAINT ck_transactions_source CHECK (source IN ('MANUAL', 'RECURRING_BILL', 'INVESTMENT_INCOME',
        'INSURANCE_PREMIUM', 'LOAN_REGISTRATION', 'BORROWING_REGISTRATION', 'IMPORT',
        'CROSS_LEDGER', 'LOAN_REPAYMENT_OFFSET')),
    CONSTRAINT ck_transactions_amount CHECK (amount > 0),
    CONSTRAINT ck_transactions_exchange_rate CHECK (exchange_rate > 0),
    CONSTRAINT ck_transactions_principal CHECK (principal_amount IS NULL OR principal_amount <= amount),
    CONSTRAINT ck_transactions_by_type CHECK (
        (type = 'TRANSFER' AND to_account_id IS NOT NULL AND category_id IS NULL
            AND principal_amount IS NULL)
        OR (type IN ('INCOME', 'EXPENSE') AND to_account_id IS NULL AND category_id IS NOT NULL)),
    CONSTRAINT ck_transactions_deleted CHECK (
        (deleted_at IS NULL AND deleted_by IS NULL)
        OR (deleted_at IS NOT NULL AND deleted_by IS NOT NULL))
);

-- 流水列表按账本和交易日期查（设计 3.2 节的 ix_transactions_ledger_id_transaction_date），同时覆盖外键 fk_transactions_ledger_id
CREATE INDEX ix_transactions_ledger_id_transaction_date ON transactions (ledger_id, transaction_date);

-- 清除任务按删除时间找已删除的交易（设计 3.2 节的 ix_transactions_deleted_at）
CREATE INDEX ix_transactions_deleted_at ON transactions (deleted_at);

-- 币种的外键列要有索引（数据库规范 6.1）
CREATE INDEX ix_transactions_currency_code ON transactions (currency_code);

-- 转出账户的复合外键 (account_id, ledger_id)（设计 3.2 节）：“有没有交易”“最早的一笔”按账户查也用它
CREATE INDEX ix_transactions_account_id ON transactions (account_id, ledger_id);

-- 转入账户的复合外键 (to_account_id, ledger_id)（设计 3.2 节）
CREATE INDEX ix_transactions_to_account_id ON transactions (to_account_id, ledger_id);

-- 分类的复合外键 (category_id, ledger_id)（设计 3.2 节；分类管理到 F-003 之前不会被违反）
CREATE INDEX ix_transactions_category_id ON transactions (category_id, ledger_id);

-- 按记账人查（设计 3.2 节的 ix_transactions_created_by；系统生成的交易为空）
CREATE INDEX ix_transactions_created_by ON transactions (created_by);

-- 按删除人查（设计 3.2 节的 ix_transactions_deleted_by）
CREATE INDEX ix_transactions_deleted_by ON transactions (deleted_by);
