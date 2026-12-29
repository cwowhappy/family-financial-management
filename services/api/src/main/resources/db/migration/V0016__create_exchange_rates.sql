-- F-005 汇率表：各源币种到目标币种的每日自动汇率（M1 里目标币种是账本的本位币；设计 3.2 节，决策 01）。
-- 方向语义：1 单位源币种等于 rate 单位目标币种，和交易上 exchange_rate 列的既有语义一致；全局字典，不带 ledger_id，全体账本共用。
-- 只存自动来源的行：手动的汇率只在交易上（数据模型 3.4 节第 4 条、BR-14），ck_exchange_rates_source 只认 'AUTO'。
-- CHECK 只防非正数：带标度的 numeric 列存入的值一律补齐到声明的标度（10 位），scale() 区分不了写入精度，
-- “最多 6 位小数”由写入前的舍入保证（ExchangeRateMath，设计 1.2.5 节）——照 V0010 交易表 exchange_rate 列的口径，列仍给 10 位余量。
CREATE TABLE exchange_rates (
    id              uuid           PRIMARY KEY,
    source_currency varchar(3)     NOT NULL,
    target_currency varchar(3)     NOT NULL,
    rate_date       date           NOT NULL,
    rate            numeric(24,10) NOT NULL,
    source          text           NOT NULL,
    created_at      timestamptz    NOT NULL,
    updated_at      timestamptz    NOT NULL,
    CONSTRAINT fk_exchange_rates_source_currency FOREIGN KEY (source_currency) REFERENCES currencies (code),
    CONSTRAINT fk_exchange_rates_target_currency FOREIGN KEY (target_currency) REFERENCES currencies (code),
    CONSTRAINT ux_exchange_rates_pair_date UNIQUE (source_currency, target_currency, rate_date),
    CONSTRAINT ck_exchange_rates_rate CHECK (rate > 0),
    CONSTRAINT ck_exchange_rates_source CHECK (source = 'AUTO')
);

-- 按币种对和日期查（取汇率走 ux_exchange_rates_pair_date 的前缀；对端外键 fk_exchange_rates_target_currency 另建索引）
CREATE INDEX ix_exchange_rates_target_currency ON exchange_rates (target_currency);
