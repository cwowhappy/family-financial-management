-- F-004 交易表的成员档案列（FS-TXN-01，设计 3.2 节）：家庭账本里的流水记成员档案，个人账本的这一列永远是空。
-- 复合外键做不了（档案不带账本的标识，它属于家庭），同一家庭的核对放在应用层（设计 2.7 节，决策 07）；
-- 引用的 member_profiles 表由 V0013 建，现有的约束不动。
ALTER TABLE transactions ADD COLUMN member_profile_id uuid;
ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_member_profile FOREIGN KEY (member_profile_id) REFERENCES member_profiles (id);
-- 按成员档案找流水（成员筛选、删除档案之前核“名下有没有交易”），也是外键 fk_transactions_member_profile 的索引
CREATE INDEX ix_transactions_member_profile_id ON transactions (member_profile_id);
