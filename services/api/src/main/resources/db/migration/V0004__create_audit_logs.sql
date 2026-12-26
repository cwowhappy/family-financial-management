-- F-001 审计日志表：安全相关动作的只追加记录（安全设计第 10 章）。
-- created_at 就是动作发生的时间，清理按它删；没有修改它的接口，updated_at 插入时和它相同。
CREATE TABLE audit_logs (
    id         uuid         PRIMARY KEY,
    user_id    uuid,
    action     text         NOT NULL,
    target     varchar(64)  NOT NULL,
    result     text         NOT NULL,
    ip_address varchar(45),
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT fk_audit_logs_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_audit_logs_action CHECK (action IN
        ('LOGIN_SUCCESS', 'LOGIN_FAILURE', 'LOGOUT', 'PASSWORD_CHANGE', 'PASSWORD_RESET_BY_OPERATOR')),
    CONSTRAINT ck_audit_logs_result CHECK (result IN ('SUCCESS', 'FAILURE'))
);

-- 按用户查动作（设计 3.2 节的 ix_audit_logs_user_id）
CREATE INDEX ix_audit_logs_user_id ON audit_logs (user_id);

-- 清理按发生时间删（设计 3.2 节的 ix_audit_logs_created_at）
CREATE INDEX ix_audit_logs_created_at ON audit_logs (created_at);
