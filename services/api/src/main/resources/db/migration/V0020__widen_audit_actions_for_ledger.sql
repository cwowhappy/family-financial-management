-- F-005 放宽审计日志的动作约束并给审计正文加落点（决策 14；设计 3.1、5.6 节），同一迁移做两件事：
-- ① ck_audit_logs_action 放宽到 11 个取值——加 LEDGER_SETTINGS_CHANGED（账本启停币种记审计，需求第 47 条）；
-- ② audit_logs 加 detail text NULL——审计正文的落点（账本设置改动的正文只带改前改后启用的币种，
--    现有列没有放正文的位置：target varchar(64) 只够放账本的标识）。
-- 已经合并的迁移不能改，照 V0015 的写法删掉旧的 CHECK、按 AuditAction 的声明次序重建同名的约束。
ALTER TABLE audit_logs DROP CONSTRAINT ck_audit_logs_action;
ALTER TABLE audit_logs ADD CONSTRAINT ck_audit_logs_action CHECK (action IN
    ('LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGOUT', 'PASSWORD_CHANGE', 'PASSWORD_RESET_BY_OPERATOR',
     'FAMILY_INVITATION_CREATED', 'FAMILY_MEMBER_JOINED', 'FAMILY_MEMBER_REMOVED',
     'FAMILY_ADMIN_TRANSFERRED', 'FAMILY_DISSOLVED', 'LEDGER_SETTINGS_CHANGED'));

ALTER TABLE audit_logs ADD COLUMN detail text;
