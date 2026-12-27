# 测试用例

| 项目 | 内容 |
|---|---|
| 版本 | v0.2 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-27） |

依据需求规格和技术设计写，自动化的测试和手工的验收都以它为准。写法见 [feature 开发](../../README.md)，覆盖的要求见[测试规范](../../../standards/测试规范.md)。

## 1. 依据

| 文档 | 版本 |
|---|---|
| [需求规格](../requirements/README.md) | v0.1（已通过） |
| [技术设计](../design/README.md) | v0.1 |
| [技术决策记录](../adr/README.md) | v0.1 |

功能点：FS-ACT-01、FS-ACT-02、FS-ACT-03、FS-ACT-04、FS-TXN-01、FS-TXN-03（只含同币种）、FS-TXN-04（只含分类带标记的一种方式）、FS-TXN-06。用户故事：US-ACT-01 到 US-ACT-04、US-TXN-01、US-TXN-03、US-TXN-05、US-TXN-14。操作流程：F-01 的第 4 到 6 步、F-03（不含标签和附件）、F-04（同币种）。

约定：“验收 N”是需求规格第 2 章的第 N 条；“设计 x.y 节”指技术设计的 x.y 节。层级五种：单元、接口、数据层、端到端、手工验收。用例之间互不依赖，时间由测试里可以拨动的 `Clock` 控制（按 `Asia/Shanghai` 算“今天”）。接口测试分两类：只验参数校验的用 MockMvc 独立环境的切片测试，不连库，里面没有安全过滤链；没有登录（401）、必须先改密码、跨站、访问别人的账本（403）这些由过滤器和权限判定给出的结果，和要看余额、总数、幂等这些结果的一样，用 `@SpringBootTest` 加 Testcontainers，从接口一直到数据库（实现就是这样放的，ACT-I01、ACT-I02 在集成测试里）。

## 2. 拆出来的文档

| 文档 | 内容 | 数量 |
|---|---|---|
| [资金账户](资金账户.md) | `Account` 的规则、余额的计算、6 个账户接口、账户表的约束、余额和默认值的查询 | 78 |
| [记账](记账.md) | `Transaction` 的规则、跨聚合的检查、记一笔、转账、编辑和删除的接口、幂等、分类的只读查询、交易表和幂等键表的约束、清除任务 | 92 |
| [页面、端到端与手工验收](页面、端到端与手工验收.md) | 页面的规则、四条操作流程、产品负责人手工核对的验收要点 | 35 |

## 3. 验收标准到用例的对照

需求规格的 52 条验收标准，每条都有落点。

| 验收标准 | 自动化的用例 | 手工验收 |
|---|---|---|
| 1 添加账户、名称的规则 | ACT-U03、ACT-I11、ACT-I14、ACT-I16、WEB-U16 | MAN-11 |
| 2 账户类别、币种 | ACT-U01、ACT-U04、ACT-I11、ACT-I12、ACT-I15 | MAN-11 |
| 3 信用卡的条款 | ACT-U02、ACT-U03、ACT-I13、ACT-I16、ACT-I17、ACT-I50、ACT-I51、WEB-U13 | MAN-11 |
| 4 图标 | ACT-U01、WEB-U13 | MAN-11 |
| 5 编辑账户 | ACT-U05、ACT-I29、ACT-I30、ACT-I37 | MAN-11 |
| 6 有交易之后不能改币种和类型 | ACT-U06、ACT-U07、ACT-I30、ACT-I31、WEB-U14 | MAN-11 |
| 7 没有账户时首页的提示 | WEB-U01、WEB-U01a、E2E-11 | MAN-19 |
| 8 期初余额和期初日期 | ACT-U08、ACT-U09、ACT-I11、ACT-I18、ACT-I20、ACT-I35、ACT-I50、ACT-I51 | MAN-12 |
| 9 改期初后余额重算 | ACT-I32、ACT-I37a、TXN-D05 | MAN-12 |
| 10 交易不早于期初日期；期初日期不能改到交易之后 | ACT-U10、ACT-I33、ACT-I33a、ACT-I34、TXN-U13、TXN-I21、TXN-I35、WEB-U15 | MAN-12 |
| 11 现金账户的余额 | ACT-U12、ACT-I06、ACT-I07、ACT-D08、TXN-D05 | MAN-13 |
| 12 信用账户的欠款 | ACT-U12、ACT-I06、ACT-I06a、ACT-I13 | MAN-13 |
| 13 原币余额和本位币金额 | ACT-I06、WEB-U02 | MAN-13 |
| 14 信用卡的欠款、已用、可用 | ACT-U13、ACT-I13、WEB-U02、WEB-U03 | MAN-13、MAN-20 |
| 15 余额为负标红 | ACT-U12、TXN-I30、WEB-U02 | MAN-20 |
| 16 两项合计，含已归档 | ACT-I06、ACT-I42、E2E-13 | MAN-13 |
| 17 记账后余额和合计立即更新 | ACT-I07、ACT-I32、TXN-I15、TXN-I16、TXN-I32、TXN-I43、TXN-I48、E2E-11、E2E-12 | MAN-13 |
| 18 点开账户看流水 | ACT-I42、TXN-I09 | MAN-13 |
| 19 归档后不在选择里 | ACT-U11、ACT-I42、WEB-U17 | MAN-14 |
| 20 归档账户的流水和余额保留 | ACT-I42 | MAN-14 |
| 21 取消归档 | ACT-U11、ACT-U11a、ACT-I46、ACT-I47、WEB-U17 | MAN-14 |
| 22 有欠款的信用卡不能归档 | ACT-U11、ACT-I43、ACT-I44、WEB-U17 | MAN-14 |
| 23 记一笔的字段和默认值 | TXN-U01、TXN-U02、TXN-I15、TXN-I16、TXN-I61、WEB-U05 | MAN-15 |
| 24 金额的规则 | TXN-U04、TXN-U10、TXN-I17、TXN-I22、TXN-I63、TXN-I64、WEB-U06 | 无 |
| 25 账户必须是可以用的现金账户 | TXN-U10、TXN-I18、TXN-I34、WEB-U05、WEB-U09 | MAN-15 |
| 26 分类的规则 | TXN-U10、TXN-I19、WEB-U05 | MAN-15 |
| 27 交易日期的规则 | TXN-U11、TXN-U12、TXN-I20、TXN-I21、TXN-I35、WEB-U18 | 无 |
| 28 备注的长度 | TXN-I17 | 无 |
| 29 状态、来源、本金金额、本位币金额 | TXN-U01 到 TXN-U03、TXN-I15、TXN-I16 | 无 |
| 30 余额立即更新 | ACT-I07、TXN-I15、TXN-I32、E2E-11 | MAN-13 |
| 31 余额为负时提示、不阻止 | TXN-I30、TXN-I37、WEB-U08 | MAN-20 |
| 32 默认选上次使用的 | TXN-I55、TXN-I55a、TXN-I56 到 TXN-I58、TXN-I58a、WEB-U05 | 无 |
| 33 流水里的“本金”标记 | TXN-I06、TXN-I09a、TXN-I16、WEB-U10、E2E-14 | MAN-18 |
| 34 幂等 | TXN-I14、TXN-I24 到 TXN-I29、TXN-I36、TXN-U14、TXN-D07、TXN-D08、WEB-U07 | 无 |
| 35 转账的账户 | TXN-U06、TXN-U10、TXN-I33、TXN-I34、WEB-U09 | MAN-16 |
| 36 转账不计收支、两个余额同时更新 | TXN-U05、TXN-I32、E2E-13 | MAN-16 |
| 37 转账日期的规则 | TXN-U13、TXN-I35 | 无 |
| 38 转账在两个账户的流水里都能看到 | TXN-I06、TXN-I09、WEB-U10、E2E-13 | MAN-16 |
| 39 转账的幂等 | TXN-I36 | 无 |
| 40 编辑流水、类型不能改 | TXN-U07、TXN-I43、TXN-I44、TXN-I46、TXN-I46a、TXN-I47、TXN-I62、WEB-U12 | MAN-17 |
| 41 改分类后本金金额跟着变 | TXN-U08、TXN-I45 | MAN-17、MAN-18 |
| 42 逻辑删除 | TXN-U09、TXN-I48 到 TXN-I50、TXN-D03 | MAN-17 |
| 43 满 30 天清除 | TXN-D09；登记到《总体架构》靠文档核对 | 无 |
| 44 流水列表的内容、顺序、分页 | TXN-I05 到 TXN-I09、TXN-I09a、TXN-D06、WEB-U10、WEB-U11 | 无 |
| 45 从列表进入编辑和删除 | WEB-U11、WEB-U12 | MAN-19 |
| 46 只作用于自己的账本 | ACT-I03、ACT-I10、ACT-I23、ACT-I25、ACT-I28、ACT-I41、TXN-I03、TXN-I13、TXN-I40、TXN-I53 | 无 |
| 47 引用的对象必须属于本账本、可以用 | TXN-I18、TXN-I19、TXN-I46、ACT-D05、TXN-D02 | 无 |
| 48 跨站的请求改不了数据 | ACT-I19、ACT-I38、ACT-I49、TXN-I59、TXN-I60 | 无 |
| 49 操作流程 F-01 的后半 | E2E-11 | MAN-19 |
| 50 操作流程 F-03 | E2E-12 | MAN-19 |
| 51 操作流程 F-04 | E2E-13 | MAN-19 |
| 52 清除任务登记到《总体架构》 | 文档核对 | 无 |

## 4. 规格里“异常与边界”的对照

| 功能点 | 条目 | 用例 |
|---|---|---|
| FS-ACT-01 | 名称与账本内已有账户重复 | ACT-I14、ACT-I36、WEB-U16 |
| | 账单日与还款日相同 | ACT-U03 的最后一行 |
| FS-ACT-02 | 把期初日期改到某笔已有交易之后 | ACT-U10、ACT-I33、ACT-I34、WEB-U15 |
| | 想把更早的流水记进来：提前期初日期 | ACT-U08、ACT-I34 |
| FS-ACT-03 | 现金账户余额为负 | ACT-U12、TXN-I30、WEB-U02、MAN-20 |
| | 信用卡可用额度为负 | ACT-U13、WEB-U03、MAN-20 |
| FS-ACT-04 | 归档时账户余额不为 0 | ACT-U11、ACT-I42 |
| FS-TXN-01 | 金额为 0 或负数 | TXN-U04、TXN-I17 |
| | 跨币种且取不到汇率 | 不在本 feature，随 F-005 |
| | 账户已归档 | TXN-I18 |
| | 余额变为负数 | TXN-I30 |
| FS-TXN-03 | 转出账户与转入账户相同 | TXN-U06、TXN-I33、WEB-U09 |
| | 要转到另一个账本的账户 | 不在本 feature，随 F-004 以后（跨账本往来） |
| | 任一方是信用卡 | TXN-I34 |
| FS-TXN-04 | 本金金额不会大于交易金额 | TXN-U02、TXN-U08、TXN-D03 |
| FS-TXN-06 | 修改后的交易日期早于账户期初日期 | TXN-I46 |
| | 删除跨账本往来中的一笔 | 不在本 feature，随 F-004 以后 |

## 5. 每个接口的用例

测试规范要求每个接口至少四个用例：没有登录、处在必须先改密码的状态、访问别人的账本、有权限。个人账本只有所有者有权限，“已登录但没有权限”用“必须先改密码”的状态代替（和 F-001 相同）。

| 接口 | 用例 | 数量 |
|---|---|---|
| `GET /ledgers/{ledgerId}/accounts` | ACT-I01 到 ACT-I07（含 I06a） | 8 |
| `POST /ledgers/{ledgerId}/accounts` | ACT-I08 到 ACT-I20（含 I16a）、ACT-I50 | 15 |
| `GET /ledgers/{ledgerId}/accounts/{accountId}` | ACT-I21 到 ACT-I25 | 5 |
| `PUT /ledgers/{ledgerId}/accounts/{accountId}` | ACT-I26 到 ACT-I38（含 I33a、I37a）、ACT-I51 | 16 |
| `POST …/accounts/{accountId}/archive`、`…/unarchive` | ACT-I39 到 ACT-I49 | 11 |
| `GET /ledgers/{ledgerId}/transactions` | TXN-I01 到 TXN-I09（含 I09a） | 10 |
| `POST /ledgers/{ledgerId}/transactions`（记一笔和转账） | TXN-I11 到 TXN-I37（含 I14a）、TXN-I61、TXN-I63、TXN-I64 | 31 |
| `GET`、`PUT`、`DELETE /ledgers/{ledgerId}/transactions/{transactionId}` | TXN-I38 到 TXN-I50（含 I46a）、TXN-I62 | 15 |
| `GET /ledgers/{ledgerId}/categories`、`GET …/transaction-defaults` | TXN-I51 到 TXN-I58（含 I58a） | 9 |
| 跨站的写请求（五个写接口共用） | TXN-I59、TXN-I60 | 2 |

跨站的用例对每个写接口各跑一遍，不重复计入。
