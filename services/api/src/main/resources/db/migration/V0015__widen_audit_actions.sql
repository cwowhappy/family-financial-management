-- F-004 放宽审计日志的动作约束（决策 11）：家庭功能要记生成邀请、成员加入、移除成员、转让管理员、解散家庭五个动作。
-- 已经合并的迁移不能改，用新的迁移删掉旧的 CHECK 再按 10 个取值重建同名的约束（取值和次序照 AuditAction 的声明次序）。
ALTER TABLE audit_logs DROP CONSTRAINT ck_audit_logs_action;
ALTER TABLE audit_logs ADD CONSTRAINT ck_audit_logs_action CHECK (action IN
    ('LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGOUT', 'PASSWORD_CHANGE', 'PASSWORD_RESET_BY_OPERATOR',
     'FAMILY_INVITATION_CREATED', 'FAMILY_MEMBER_JOINED', 'FAMILY_MEMBER_REMOVED',
     'FAMILY_ADMIN_TRANSFERRED', 'FAMILY_DISSOLVED'));
