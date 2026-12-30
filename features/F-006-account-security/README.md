# 账号安全与 M1 收尾

| 项目 | 内容 |
|---|---|
| 中文名称 | 账号安全与 M1 收尾 |
| 一句话说明 | 账号安全页里绑定和解绑手机号（短信验证码）与微信（开放平台扫码授权）、用短信验证码找回密码、手机号以 AES-256-GCM 加密存储加盲索引；M1 收尾：完成标志逐条回归、领域层之外定下覆盖率门槛、关闭里程碑 |
| 所属的里程碑 | M1 基础记账 |
| 状态 | 测试中 |
| 涉及的产品模块 | 账号、家庭与账本；安全与隐私；收支管理；资金账户；通用与设置 |
| 涉及的代码库 | `apps/web`、`services/api` |
| 关联的 issue | [#18](https://github.com/cwowhappy/family-financial-management/issues/18) |
| 关联的 PR | [#32](https://github.com/cwowhappy/family-financial-management/pull/32)（已合并，2026-12-30） |

各份文档的入口：

- 需求规格：[requirements/README.md](requirements/README.md)
- 技术设计：[design/README.md](design/README.md)
- 技术决策记录：[adr/README.md](adr/README.md)
- 测试用例：[test-cases/README.md](test-cases/README.md)
- 计划：[plan/README.md](plan/README.md)
- 执行记录：[execution/README.md](execution/README.md)
- 测试与验收：[testing/README.md](testing/README.md)

写法见 [feature 开发](../README.md)。
