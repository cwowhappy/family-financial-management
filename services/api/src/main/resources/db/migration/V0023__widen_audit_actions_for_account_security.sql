-- F-006 放宽审计日志的动作约束（F-006 设计 3.1、5.5 节）：加手机号的绑定与解绑、微信的绑定与解绑、
-- 短信找回密码五个动作（AuditAction 接在 V0020 的十一个取值之后），ck_audit_logs_action 从 11 个取值放宽到 16 个。
-- 编号按任务落地的先后排（控制者的裁决：微信建表的 V0024 归 Task 4，与计划原文的编号对调）。
-- 已经合并的迁移不能改，照 V0015、V0020 的写法删掉旧的 CHECK、按 AuditAction 的声明次序重建同名的约束。
ALTER TABLE audit_logs DROP CONSTRAINT ck_audit_logs_action;
ALTER TABLE audit_logs ADD CONSTRAINT ck_audit_logs_action CHECK (action IN
    ('LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGOUT', 'PASSWORD_CHANGE', 'PASSWORD_RESET_BY_OPERATOR',
     'FAMILY_INVITATION_CREATED', 'FAMILY_MEMBER_JOINED', 'FAMILY_MEMBER_REMOVED',
     'FAMILY_ADMIN_TRANSFERRED', 'FAMILY_DISSOLVED', 'LEDGER_SETTINGS_CHANGED',
     'PHONE_BOUND', 'PHONE_UNBOUND', 'WECHAT_BOUND', 'WECHAT_UNBOUND', 'PASSWORD_RESET_BY_SMS'));
