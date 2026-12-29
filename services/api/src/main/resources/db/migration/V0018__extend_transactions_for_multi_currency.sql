-- F-005 交易表的多币种八列（设计 3.2 节，决策 05、06）：实扣金额和汇率来源（外币消费）、
-- 转账两腿各带币种金额和本位币金额、汇兑损益行的关联列。既有转账行回填成两腿（都是同币种、汇率 1）。
-- fk_transactions_related 带 ON DELETE CASCADE 是数据库规范第 4 章“默认不级联”之外在设计 1.4.5 节写明的例外：
-- 汇兑损益行随转账增删改（需求第 34 条），物理清除转账行时由数据库连带删掉指向它的损益行，
-- 两条按批清除路径不必先删损益行。列语义的调整（不改列）：转账行的 exchange_rate 仍是“本行金额的币种→本位币”，
-- 表单上那条转出→转入在 conversion_rate；外币消费的 exchange_rate 是“原币→账户币种”、
-- base_amount = settled_amount × (账户币种→本位币)，是唯一打破“base = amount × exchange_rate”的地方。
ALTER TABLE transactions ADD COLUMN exchange_rate_source text NOT NULL DEFAULT 'AUTO';
ALTER TABLE transactions ADD COLUMN settled_amount numeric(19,4);
ALTER TABLE transactions ADD COLUMN to_currency_code varchar(3);
ALTER TABLE transactions ADD COLUMN to_amount numeric(19,4);
ALTER TABLE transactions ADD COLUMN to_exchange_rate numeric(24,10);
ALTER TABLE transactions ADD COLUMN to_base_amount numeric(19,2);
ALTER TABLE transactions ADD COLUMN conversion_rate numeric(24,10);
ALTER TABLE transactions ADD COLUMN related_transaction_id uuid;

-- 既有转账行回填两腿：迁移之前转账只有一组金额字段，两腿都按“同币种、汇率 1”补
UPDATE transactions SET to_currency_code = currency_code, to_amount = amount,
       to_exchange_rate = exchange_rate, to_base_amount = base_amount, conversion_rate = exchange_rate
WHERE type = 'TRANSFER';

-- 转入币种的外键（数据库规范 3.3）：币种是全局字典，不用复合外键圈账本
ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_to_currency_code FOREIGN KEY (to_currency_code) REFERENCES currencies (code);
-- 汇兑损益行指向转账的复合外键（复用 V0010 建的 ux_transactions_id_ledger_id）：把关联圈在本账本里
ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_related FOREIGN KEY (related_transaction_id, ledger_id)
    REFERENCES transactions (id, ledger_id) ON DELETE CASCADE;

-- 汇兑损益的取值进来（决策 06），重建 source 的 CHECK（原来的九个取值照 V0010 抄，加 FX_GAIN_LOSS）
ALTER TABLE transactions DROP CONSTRAINT ck_transactions_source;
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_source CHECK (source IN ('MANUAL', 'RECURRING_BILL', 'INVESTMENT_INCOME',
    'INSURANCE_PREMIUM', 'LOAN_REGISTRATION', 'BORROWING_REGISTRATION', 'IMPORT',
    'CROSS_LEDGER', 'LOAN_REPAYMENT_OFFSET', 'FX_GAIN_LOSS'));

-- by_type 扩展（设计 1.4.1 节的表）：转账行两腿的五列全非空、实扣和关联为空；
-- 收入支出行两腿的五列全空；损益行（source = FX_GAIN_LOSS）必有关联、无实扣，其余行必无关联
ALTER TABLE transactions DROP CONSTRAINT ck_transactions_by_type;
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_by_type CHECK (
    (type = 'TRANSFER' AND to_account_id IS NOT NULL AND category_id IS NULL AND principal_amount IS NULL
        AND settled_amount IS NULL AND related_transaction_id IS NULL
        AND to_currency_code IS NOT NULL AND to_amount IS NOT NULL AND to_exchange_rate IS NOT NULL
        AND to_base_amount IS NOT NULL AND conversion_rate IS NOT NULL)
    OR (type IN ('INCOME', 'EXPENSE') AND to_account_id IS NULL AND category_id IS NOT NULL
        AND to_currency_code IS NULL AND to_amount IS NULL AND to_exchange_rate IS NULL
        AND to_base_amount IS NULL AND conversion_rate IS NULL
        AND ((source = 'FX_GAIN_LOSS' AND related_transaction_id IS NOT NULL AND settled_amount IS NULL)
          OR (source <> 'FX_GAIN_LOSS' AND related_transaction_id IS NULL))));

-- 实扣、转入金额和两条汇率必须是正数或空（设计 3.2 节的 ck_transactions_amounts）
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_amounts CHECK (
    (settled_amount IS NULL OR settled_amount > 0)
    AND (to_amount IS NULL OR to_amount > 0)
    AND (to_exchange_rate IS NULL OR to_exchange_rate > 0)
    AND (conversion_rate IS NULL OR conversion_rate > 0));
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_exchange_rate_source CHECK (exchange_rate_source IN ('AUTO', 'MANUAL'));

-- 汇兑损益按转账找（编辑、删除转账时联动）；列带上 ledger_id 是数据库规范 6.1 的口径：
-- 复合外键 fk_transactions_related 的两列 (related_transaction_id, ledger_id) 要恰好是某个索引开头的那几列
CREATE INDEX ix_transactions_related_transaction_id ON transactions (related_transaction_id, ledger_id);
-- 转入币种的外键列要有索引（数据库规范 6.1）
CREATE INDEX ix_transactions_to_currency_code ON transactions (to_currency_code);
