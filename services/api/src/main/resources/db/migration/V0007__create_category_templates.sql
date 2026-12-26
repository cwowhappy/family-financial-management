-- F-001 预置分类的种子表：功能规格总览 5.1 节的两张表，收入 24 行、支出 29 行；创建账本时复制进 categories（BR-09，设计 3.3 节）。
-- 参考数据要能重复执行（数据库规范 5.6）：INSERT … ON CONFLICT (type, name) DO NOTHING。
-- 标识用固定的值：参考行不会被业务引用，代码里只认 (type, name)（设计 3.2 节）。sort_order 按表里的顺序从 1 起：
-- 收入 1 到 24、支出 1 到 29；被动收入 7 行、本金往来的收入 6 行、支出 5 行，标记照总览的两张表。
CREATE TABLE category_templates (
    id                 uuid         PRIMARY KEY,
    type               text         NOT NULL,
    name               varchar(10)  NOT NULL,
    is_passive_income  boolean      NOT NULL,
    is_principal_flow  boolean      NOT NULL,
    sort_order         integer      NOT NULL,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT ux_category_templates_type_name UNIQUE (type, name),
    CONSTRAINT ck_category_templates_type CHECK (type IN ('INCOME', 'EXPENSE'))
);

-- 收入分类（总览 5.1 节，按表里的顺序）
INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'INCOME', '工资收入', false, false, 1,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000002', 'INCOME', '奖金与津贴', false, false, 2,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000003', 'INCOME', '兼职与劳务', false, false, 3,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000004', 'INCOME', '经营收入', false, false, 4,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000005', 'INCOME', '利息收入', true, false, 5,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000006', 'INCOME', '租金收入', true, false, 6,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000007', 'INCOME', '年金领取', true, false, 7,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000008', 'INCOME', '保单分红', true, false, 8,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000009', 'INCOME', '养老金', true, false, 9,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000010', 'INCOME', '其他投资收益', true, false, 10,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000011', 'INCOME', '投资转回', true, true, 11,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000012', 'INCOME', '公积金提取', false, true, 12,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000013', 'INCOME', '收回借款', false, true, 13,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000014', 'INCOME', '借入款项', false, true, 14,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000015', 'INCOME', '贷款放款', false, true, 15,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000016', 'INCOME', '资产处置回款', false, true, 16,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000017', 'INCOME', '家庭转入', false, false, 17,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000018', 'INCOME', '成员投入', false, false, 18,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000019', 'INCOME', '退款', false, false, 19,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000020', 'INCOME', '报销款', false, false, 20,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000021', 'INCOME', '保险理赔', false, false, 21,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000022', 'INCOME', '保单返还', false, false, 22,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000023', 'INCOME', '汇兑收益', false, false, 23,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000024', 'INCOME', '其他收入', false, false, 24,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

-- 支出分类（总览 5.1 节，按表里的顺序）
INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000025', 'EXPENSE', '餐饮', false, false, 1,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000026', 'EXPENSE', '交通', false, false, 2,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000027', 'EXPENSE', '购物', false, false, 3,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000028', 'EXPENSE', '居住', false, false, 4,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000029', 'EXPENSE', '通讯', false, false, 5,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000030', 'EXPENSE', '医疗', false, false, 6,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000031', 'EXPENSE', '教育', false, false, 7,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000032', 'EXPENSE', '娱乐', false, false, 8,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000033', 'EXPENSE', '旅行', false, false, 9,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000034', 'EXPENSE', '人情往来', false, false, 10,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000035', 'EXPENSE', '保险', false, false, 11,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000036', 'EXPENSE', '育儿', false, false, 12,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000037', 'EXPENSE', '宠物', false, false, 13,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000038', 'EXPENSE', '汽车养护', false, false, 14,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000039', 'EXPENSE', '税费', false, false, 15,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000040', 'EXPENSE', '手续费', false, false, 16,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000041', 'EXPENSE', '利息支出', false, false, 17,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000042', 'EXPENSE', '坏账损失', false, false, 18,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000043', 'EXPENSE', '信用卡还款', false, false, 19,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000044', 'EXPENSE', '贷款还款', false, false, 20,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000045', 'EXPENSE', '投资转入', false, true, 21,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000046', 'EXPENSE', '借出款', false, true, 22,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000047', 'EXPENSE', '归还借款', false, true, 23,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000048', 'EXPENSE', '购置资产', false, true, 24,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000049', 'EXPENSE', '公积金养老金缴存', false, true, 25,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000050', 'EXPENSE', '转给家庭', false, false, 26,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000051', 'EXPENSE', '转给成员', false, false, 27,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000052', 'EXPENSE', '汇兑损失', false, false, 28,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;

INSERT INTO category_templates (id, type, name, is_passive_income, is_principal_flow, sort_order, created_at, updated_at)
VALUES ('00000000-0000-0000-0000-000000000053', 'EXPENSE', '其他支出', false, false, 29,
        '2026-01-01 00:00:00+00', '2026-01-01 00:00:00+00')
ON CONFLICT (type, name) DO NOTHING;
