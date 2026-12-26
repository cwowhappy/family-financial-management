-- F-001 币种表：ISO 4217 的法定货币字典（数据模型 3.10 节）。别的表引用币种时外键指向 code（设计 3.2 节）。
-- 这次预置人民币一行，其余币种随 F-005 预置；主键按规范仍是 id，代码里不用到它。
CREATE TABLE currencies (
    id           uuid         PRIMARY KEY,
    code         varchar(3)   NOT NULL,
    numeric_code varchar(3)   NOT NULL,
    name         varchar(50)  NOT NULL,
    decimals     integer      NOT NULL,
    symbol       varchar(10),
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT ux_currencies_code UNIQUE (code),
    CONSTRAINT ck_currencies_decimals CHECK (decimals BETWEEN 0 AND 4)
);

-- 参考数据要能重复执行（数据库规范 5.6）。标识用固定的值：参考行不会被业务引用，代码里只认 code（设计 3.2 节）。
INSERT INTO currencies (id, code, numeric_code, name, decimals, symbol, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'CNY', '156', '人民币', 2, '¥',
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (code) DO NOTHING;
