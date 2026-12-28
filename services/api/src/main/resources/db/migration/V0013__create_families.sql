-- F-004 家庭相关的四张表：家庭、成员关系、邀请、成员档案（FS-ACC-03 到 09，设计 3.2 节）。
-- 家庭的名称不唯一（同名的家庭各自独立，验收 5）；成员关系、邀请、档案是家庭的从表或独立的档案表，
-- 唯一性各由一条带条件的唯一索引兜底：一个用户同时只有一条状态正常的成员关系（ux_family_memberships_active_user，BR-01，决策 03）、
-- 同一家庭同时只有一条状态有效的邀请（ux_invitations_family_active，ACC-R02）、一条成员关系至多绑定一个档案（ux_member_profiles_membership，BR-03）。
-- ledgers.family_id 是 F-001 建表时留给家庭账本的列，这里补上外键（设计 V0006 的注释）。
CREATE TABLE families (
    id          uuid         PRIMARY KEY,
    name        varchar(20)  NOT NULL,
    avatar      varchar(64)  NOT NULL,
    status      text         NOT NULL,
    created_by  uuid         NOT NULL,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_families_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_families_status CHECK (status IN ('ACTIVE', 'DISSOLVED')),
    CONSTRAINT ck_families_name CHECK (char_length(name) BETWEEN 2 AND 20)
);
CREATE INDEX ix_families_created_by ON families (created_by);

CREATE TABLE family_memberships (
    id           uuid         PRIMARY KEY,
    family_id    uuid         NOT NULL,
    user_id      uuid         NOT NULL,
    role         text         NOT NULL,
    status       text         NOT NULL,
    join_method  text         NOT NULL,
    joined_at    timestamptz  NOT NULL,
    left_at      timestamptz,
    left_reason  text,
    created_by   uuid         NOT NULL,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    CONSTRAINT fk_family_memberships_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_family_memberships_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_family_memberships_role CHECK (role IN ('ADMIN', 'MEMBER', 'READ_ONLY')),
    CONSTRAINT ck_family_memberships_status CHECK (status IN ('ACTIVE', 'LEFT', 'REMOVED')),
    CONSTRAINT ck_family_memberships_join_method CHECK (join_method IN ('CREATED', 'INVITED')),
    CONSTRAINT ck_family_memberships_left CHECK (
        (status = 'ACTIVE' AND left_at IS NULL AND left_reason IS NULL)
        OR (status <> 'ACTIVE' AND left_at IS NOT NULL
            AND left_reason IN ('VOLUNTARY', 'REMOVED', 'DISSOLVED')))
);
-- 按家庭取成员（成员列表、聚合加载）和外键 fk_family_memberships_family_id
CREATE INDEX ix_family_memberships_family_id ON family_memberships (family_id, status);
-- 按用户找状态正常的成员关系（ledger 的端口、BR-01 的兜底）：一个用户同时最多一条
CREATE UNIQUE INDEX ux_family_memberships_active_user ON family_memberships (user_id)
    WHERE status = 'ACTIVE';
-- 已结束的记录按用户查（不在本 feature 的页面上，给外键 fk_family_memberships_user_id 和以后的“加入过哪些家庭”）
CREATE INDEX ix_family_memberships_user_id ON family_memberships (user_id);

CREATE TABLE invitations (
    id          uuid         PRIMARY KEY,
    family_id   uuid         NOT NULL,
    code        varchar(8)   NOT NULL,
    status      text         NOT NULL,
    created_by  uuid         NOT NULL,
    expires_at  timestamptz  NOT NULL,
    used_by     uuid,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_invitations_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_invitations_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_invitations_used_by FOREIGN KEY (used_by) REFERENCES users (id),
    CONSTRAINT ux_invitations_code UNIQUE (code),
    CONSTRAINT ck_invitations_status CHECK (status IN ('ACTIVE', 'USED', 'INVALID')),
    CONSTRAINT ck_invitations_code CHECK (code ~ '^[2-9A-HJ-NP-Z]{8}$'),
    CONSTRAINT ck_invitations_used CHECK ((status = 'USED') = (used_by IS NOT NULL))
);
-- 按邀请码找邀请（接受邀请）：ux_invitations_code
-- 按家庭取邀请（聚合加载）和外键 fk_invitations_family_id
CREATE INDEX ix_invitations_family_id ON invitations (family_id, status);
-- 同一家庭同时只有一个有效邀请（ACC-R02 的兜底）
CREATE UNIQUE INDEX ux_invitations_family_active ON invitations (family_id)
    WHERE status = 'ACTIVE';
CREATE INDEX ix_invitations_created_by ON invitations (created_by);
CREATE INDEX ix_invitations_used_by ON invitations (used_by);

CREATE TABLE member_profiles (
    id             uuid         PRIMARY KEY,
    family_id      uuid         NOT NULL,
    name           varchar(20)  NOT NULL,
    relationship   text         NOT NULL,
    birth_date     date,
    membership_id  uuid,
    status         text         NOT NULL,
    created_by     uuid         NOT NULL,
    created_at     timestamptz  NOT NULL,
    updated_at     timestamptz  NOT NULL,
    CONSTRAINT fk_member_profiles_family_id FOREIGN KEY (family_id) REFERENCES families (id),
    CONSTRAINT fk_member_profiles_membership_id FOREIGN KEY (membership_id) REFERENCES family_memberships (id),
    CONSTRAINT fk_member_profiles_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_member_profiles_relationship CHECK (relationship IN
        ('SELF', 'SPOUSE', 'CHILD', 'PARENT', 'SIBLING', 'OTHER')),
    CONSTRAINT ck_member_profiles_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_member_profiles_name CHECK (char_length(name) BETWEEN 1 AND 20)
);
-- 按家庭取档案（记账的成员选择、成员列表）和外键 fk_member_profiles_family_id
CREATE INDEX ix_member_profiles_family_id ON member_profiles (family_id, status);
-- 一个成员最多绑定一个档案（BR-03）；非空的 membership_id 都在里面，外键 fk_member_profiles_membership_id 也用它
CREATE UNIQUE INDEX ux_member_profiles_membership ON member_profiles (membership_id)
    WHERE membership_id IS NOT NULL;
CREATE INDEX ix_member_profiles_created_by ON member_profiles (created_by);

-- F-001 建表时留给 F-004 的外键（设计 V0006 的注释）
ALTER TABLE ledgers
    ADD CONSTRAINT fk_ledgers_family_id FOREIGN KEY (family_id) REFERENCES families (id);
-- ux_ledgers_family_id_active 是带条件的；按家庭找账本走它，这里的外键索引给 fk_ledgers_family_id
CREATE INDEX ix_ledgers_family_id ON ledgers (family_id);
