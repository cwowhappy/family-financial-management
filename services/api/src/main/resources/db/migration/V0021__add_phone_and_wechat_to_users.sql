-- F-006 给 users 加手机号和微信的五列（安全设计第 6 章；设计 3.2 节）：手机号存 AES-256-GCM 的密文（含版本和初始向量）
-- 和盲索引（HMAC-SHA256）；唯一约束建在盲索引列上、不建在密文列上（决策 06）——密文带随机初始向量，同一个号码两次加密的
-- 列值不同，约束建在密文列会误拦“解绑后再绑同一个号”；盲索引对规范形式（E.164）恒等，查重和约束用的是同一个值。
-- 微信标识明文存、加唯一约束（需求第 39 条）。五列都可空：绑定可选；PostgreSQL 的唯一约束不拦 NULL，没绑定的行互不干扰。
ALTER TABLE users ADD COLUMN phone_ciphertext  text;
ALTER TABLE users ADD COLUMN phone_blind_index text;
ALTER TABLE users ADD COLUMN phone_bound_at    timestamptz;
ALTER TABLE users ADD COLUMN wechat_openid     text;
ALTER TABLE users ADD COLUMN wechat_bound_at   timestamptz;

ALTER TABLE users ADD CONSTRAINT ux_users_phone_blind_index UNIQUE (phone_blind_index);
ALTER TABLE users ADD CONSTRAINT ux_users_wechat_openid     UNIQUE (wechat_openid);
