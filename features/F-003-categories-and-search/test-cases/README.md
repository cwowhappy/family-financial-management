# 测试用例

| 项目 | 内容 |
|---|---|
| 版本 | v0.10 |
| 日期 | 2026-12-30 |
| 状态 | 已通过（2026-12-27；WEB-U21 的日期范围说法随 F-006 的日期控件更正，见页面、端到端与手工验收.md） |

依据需求规格和技术设计写，自动化的测试和手工的验收都以它为准。写法见 [feature 开发](../../README.md)，覆盖的要求见[测试规范](../../../standards/测试规范.md)。

## 1. 依据

| 文档 | 版本 |
|---|---|
| [需求规格](../requirements/README.md) | v0.1（已通过） |
| [技术设计](../design/README.md) | v0.3（已通过） |
| [技术决策记录](../adr/README.md) | v0.2（已通过） |

功能点：FS-TXN-02、FS-TXN-05、FS-SET-02。用户故事：US-TXN-02、US-TXN-04、US-SET-02。操作流程：F-03 的第 7 步（记错时在流水列表里找到那一笔并修改）。

约定：“验收 N”是需求规格第 2 章的第 N 条；“设计 x.y 节”指技术设计的 x.y 节。层级五种：单元、接口、数据层、端到端、手工验收。用例之间互不依赖，时间由测试里可以拨动的 `Clock` 控制（按 `Asia/Shanghai` 算“今天”）。接口测试分两类：只验参数校验的用 MockMvc 独立环境的切片测试，不连库，里面没有安全过滤链；没有登录（401）、必须先改密码、跨站、访问别人的账本（403）这些由过滤器和权限判定给出的结果，和要看结果、总数、合计的一样，用 `@SpringBootTest` 加 Testcontainers，从接口一直到数据库（F-002 的实现也是这样放的，ACT-I01、ACT-I02 在集成测试里）。F-002 里沿用不变的用例（分类的只读列表 TXN-I51 到 TXN-I54、流水列表的 TXN-I01 到 TXN-I09）不重写，这里的对照表照引。

## 2. 拆出来的文档

| 文档 | 内容 | 数量 |
|---|---|---|
| [分类与标签](分类与标签.md) | `Category`、`Tag` 的规则，分类的领域服务，分类的 7 个接口，标签的 4 个接口，`categories`、`tags` 的约束，合并和重算的批量更新，行锁 | 133 |
| [流水查找](流水查找.md) | 关键词的规范化，流水列表的筛选参数、排序和合计，合计用的金额 | 30 |
| [页面、端到端与手工验收](页面、端到端与手工验收.md) | 页面的规则，`useFormSubmit`，三条端到端用例，产品负责人手工核对的验收要点 | 38 |

## 3. 验收标准到用例的对照

需求规格的 53 条验收标准，每条都有落点。共 201 条（v0.2：独立预审后更正了 10 处、补了 1 条；v0.3：按计划的预审更正了约定里的一句话，用例没动；v0.4：执行 Task 1 时把 WEB-U19 的步骤改写成实际可行的做法；v0.5：执行 Task 3 时补上“带着下级挪动之后下级超过三级”的两行、加了 CAT-U05a（挂成一级）并更正 CAT-U04、CAT-I38 的写法；v0.6：执行 Task 6 时更正 CAT-I87、CAT-I101、CAT-I64、CAT-I93 的前置或步骤，CAT-I06 的前置按实际的测试写准，条数不变；v0.7：执行 Task 8 时补 SRCH-I29（关键词超过 200 字的切片用例，设计 2.3 节写了上限、用例表里原来没有）、把 SRCH-D02 的样本改成两位小数下就不相等的值；v0.8：执行 Task 14 时把 WEB-U28 回到第 1 页的地址改成和地址写法的口径一致（第 1 页不写 `page`），用例没动；v0.9：收尾核对时更正第 2 节里分类与标签的条数（133 条，v0.5 加了 CAT-U05a 之后没有跟着改），把 WEB-U26 和 E2E-17 里正数的记法改成和页面的实际渲染一致（不带加号），用例本身没动；见[用例评审](评审.md)）。

| 验收标准 | 自动化的用例 | 手工验收 |
|---|---|---|
| 1 预置分类 | CAT-I04、CAT-I05、CAT-I59、CAT-I84、CAT-I102 | MAN-21 |
| 2 新增分类、名称的规则 | CAT-U01、CAT-U02、CAT-U06、CAT-D02、CAT-I13、CAT-I14、CAT-I20 到 CAT-I28、WEB-U10 到 WEB-U14 | MAN-21 |
| 3 最多三级、父分类的类型和归属 | CAT-U05、CAT-U11、CAT-I15 到 CAT-I19、WEB-U11 | MAN-21 |
| 4 被动收入标记只有收入分类能勾 | CAT-U02、CAT-D04、CAT-I25、CAT-I27、WEB-U10 | 无 |
| 5 新增排最后 | CAT-U12、CAT-I13、CAT-I14、WEB-U20 | 无 |
| 6 新增的入口和默认类型 | WEB-U10、E2E-15 | MAN-21 |
| 7 编辑分类、类型不能改 | CAT-U03、CAT-I34、CAT-I43、CAT-I47、WEB-U15 | MAN-21 |
| 8 改父分类的规则 | CAT-U05、CAT-U05a、CAT-U06、CAT-I35 到 CAT-I40、CAT-I48、WEB-U13 | 无 |
| 9 改父分类后排最后 | CAT-U03、CAT-I35、CAT-I41 | 无 |
| 10 已隐藏的也能编辑 | CAT-I42、WEB-U15 | 无 |
| 11 隐藏 | CAT-U04、CAT-I58、CAT-I59、CAT-I63、WEB-U01 | MAN-21 |
| 12 隐藏前先处理下级 | CAT-U07、CAT-I60、CAT-I61 | MAN-21 |
| 13 取消隐藏 | CAT-U04、CAT-I73、WEB-U03、E2E-15 | MAN-21 |
| 14 取消隐藏的次序 | CAT-U09、CAT-I74 | 无 |
| 15 合并 | CAT-D05、CAT-D08、CAT-I50、CAT-I50a、CAT-I83、CAT-I91、CAT-I92 | MAN-21 |
| 16 合并的类型和目标 | CAT-U10、CAT-I85 到 CAT-I89、CAT-I94、WEB-U16 | 无 |
| 17 合并后重算本金金额 | CAT-I83、CAT-I44 | MAN-21 |
| 18 合并前先处理下级 | CAT-U07、CAT-I90、CAT-I91 | MAN-21 |
| 19 预置分类能作为来源和目标 | CAT-I84、CAT-I84a | 无 |
| 20 删除的条件 | CAT-D07、CAT-I100、CAT-I101 | 无 |
| 21 有交易的、预置的不能删 | CAT-I101、CAT-I102 | 无 |
| 22 有下级的不能删 | CAT-U08、CAT-I103 | 无 |
| 23 改本金往来标记后重算 | CAT-D06、CAT-I44、CAT-I45、CAT-I83 | MAN-21 |
| 24 改被动收入标记不重算 | CAT-I46 | 无 |
| 25 分类与标签的管理页 | CAT-I05、WEB-U01 到 WEB-U03、WEB-U30、E2E-15 | MAN-22 |
| 26 标签一栏 | TAG-I04、TAG-I08、TAG-I11、WEB-U04 到 WEB-U09 | MAN-22 |
| 27 新增标签 | TAG-U01、TAG-U02、CAT-D01、TAG-D01、TAG-D02、TAG-I04 到 TAG-I07 | MAN-22 |
| 28 改名和删除标签 | TAG-U03、TAG-I08 到 TAG-I11 | MAN-22 |
| 29 每个账本最多 50 个 | TAG-I12、WEB-U07 | MAN-22 |
| 30 删除标签不影响流水 | TAG-I11 | 无 |
| 31 筛选的条件 | SRCH-U02、SRCH-I05、SRCH-I07、SRCH-I11、SRCH-I21、WEB-U21、E2E-17 | MAN-23 |
| 32 条件之间“并且”、多选之内“或者” | SRCH-I11、SRCH-I22 | 无 |
| 33 关键词 | SRCH-U01、SRCH-I12 到 SRCH-I16、SRCH-I29 | 无 |
| 34 日期范围 | SRCH-I17、SRCH-I18、WEB-U21、WEB-U24 | MAN-23 |
| 35 金额区间 | SRCH-I19、SRCH-I20、WEB-U22 | 无 |
| 36 分类含下级、选项里有已隐藏的 | CAT-U13、SRCH-I07 到 SRCH-I09、WEB-U23 | MAN-23 |
| 37 账户多选、含已归档的 | SRCH-I05、SRCH-I06、WEB-U23 | 无 |
| 38 只搜当前账本、未删除的；排序和分页 | SRCH-I04、SRCH-I10、SRCH-I25、SRCH-I28 | 无 |
| 39 收入合计、支出合计 | SRCH-I04、SRCH-I11、SRCH-I23、SRCH-I24、SRCH-D01、SRCH-D02、WEB-U25、E2E-17 | MAN-23 |
| 40 没有找到 | SRCH-I24、WEB-U27 | MAN-23 |
| 41 点结果进详情 | CAT-I65、E2E-16 | MAN-23 |
| 42 转账的正负 | WEB-U26、E2E-17 | MAN-23 |
| 43 条件记在地址栏、取第一个、越界页码 | WEB-U24、WEB-U28 | MAN-23 |
| 44 分类选项到三级 | WEB-U20 | MAN-24 |
| 45 上次使用的分类被隐藏或合并 | CAT-I64、CAT-I93 | 无 |
| 46 编辑分类已隐藏的流水 | CAT-I65、WEB-U20 | MAN-24 |
| 47 只作用于自己的账本 | CAT-I03、CAT-I12、CAT-I18、CAT-I33、CAT-I51、CAT-I57、CAT-I82、CAT-I99、TAG-I03、TAG-I13、SRCH-I28、WEB-U29 | 无 |
| 48 引用的分类必须属于本账本 | CAT-I18、CAT-I40、CAT-I89、CAT-D03 | 无 |
| 49 跨站的请求改不了数据 | CAT-I110、CAT-I111 | 无 |
| 50 操作流程 F-03 第 7 步 | E2E-16 | MAN-25 |
| 51 `useFormSubmit` | WEB-U17 到 WEB-U19 | 无 |
| 52 集成测试的公共件 | 评审时核对这个任务和它的产出 | 无 |
| 53 第三个“动作失败”的列表收拢 | WEB-U02、WEB-U03；评审时核对 | 无 |

## 4. 规格里“异常与边界”的对照

| 功能点 | 条目 | 用例 |
|---|---|---|
| FS-TXN-02 | 超过三级：提示最多三级 | CAT-U05、CAT-I16、CAT-I38 |
| | 父分类与自己形成循环：阻止保存 | CAT-U05、CAT-I36、CAT-I37 |
| FS-SET-02 | 名称和同一父分类下的分类重复：提示重名 | CAT-U06、CAT-I20、CAT-I21、CAT-I39、WEB-U13 |
| | 把父分类合并到它的子分类：阻止，并提示 | CAT-U10、CAT-I87 |
| FS-TXN-05 | 没有符合条件的结果：提示“没有找到” | SRCH-I24、WEB-U27 |

## 5. 每个接口的用例

测试规范要求每个接口至少四个用例：没有登录、处在必须先改密码的状态、访问别人的账本、有权限（和 F-001、F-002 相同）。

| 接口 | 用例 | 数量 |
|---|---|---|
| `GET /ledgers/{ledgerId}/categories` | CAT-I01 到 CAT-I06（F-002 的 TXN-I51 到 TXN-I54 沿用） | 6 |
| 访问别人的账本的写请求（分类的六个写接口共用） | CAT-I51 | 1 |
| `POST /ledgers/{ledgerId}/categories` | CAT-I10 到 CAT-I28 | 19 |
| `PUT /ledgers/{ledgerId}/categories/{categoryId}` | CAT-I31 到 CAT-I50（含 I50a） | 21 |
| `POST …/categories/{categoryId}/hide`、`…/unhide` | CAT-I55 到 CAT-I65、CAT-I70 到 CAT-I76 | 18 |
| `POST …/categories/{categoryId}/merge` | CAT-I80 到 CAT-I94（含 I84a） | 16 |
| `DELETE /ledgers/{ledgerId}/categories/{categoryId}` | CAT-I97 到 CAT-I105 | 9 |
| `GET`、`POST /ledgers/{ledgerId}/tags`；`PUT`、`DELETE …/tags/{tagId}` | TAG-I01 到 TAG-I14（401、必须先改密码、别人的账本三条各对四个方法都发一遍） | 14 |
| `GET /ledgers/{ledgerId}/transactions` | SRCH-I04 到 SRCH-I29（F-002 的 TXN-I01 到 TXN-I09 沿用） | 26 |
| 跨站的写请求（九个写接口共用） | CAT-I110、CAT-I111 | 2 |

跨站的用例对每个写接口各跑一遍，不重复计入。
