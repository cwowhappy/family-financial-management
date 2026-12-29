# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 3 个，共 16 个（2026-12-29 开工） |
| 提交的范围 | 分支 `feature/f-005-multi-currency`，从 `main` 的 `dcb8b13` 之后起（`246291c` 是这个 feature 的第一个提交） |
| PR | |

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后答复“通过，开始开发”，和 F-001 到 F-004 相同）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。

这一遍核对在计划评审之前由独立的评审者对着代码做过两轮（[计划评审](../plan/评审.md)），开工前按下面的表复核；后面的任务在派出之前逐个再核，结果随手补进来。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 2、4、5、6、7 | `ExchangeRateRepository`（`findLatestAtOrBefore`、`upsert`）、`ExchangeRateMath`（`cross`、`round`） | 一致。派 Task 1 时对代码和用例核过：`round` 只在位数大于 6 时舍入、不补零（CUR-U03 的 7.20 两位不变）；`ExchangeRateMath` 是静态工具，不装配成 bean |
| 1 → 3、4、5、6、7 | 币种种子（31 行）和迁移的编号 | **发现一处要改**：计划让 Task 1 同时落汇率表的迁移和币种种子的迁移（V0016、V0019），中间两个版本归后面的任务，而 F-004 留下的 FAM-D01 断言正式目录的版本从 0001 起连续、没有空洞——照计划做，Task 1 到 Task 5 的全量检查都会是红的。五个迁移按任务落地的先后重排编号（V0016 汇率表、V0017 币种种子、V0018 交易加列、V0019 分类的预置行链接、V0020 审计的正文列），范围和总数不变；设计、决策记录、用例、计划同步改，见三份评审记录的“执行前核对 1” |
| 1 → 3、4、5、6、7 | 迁移的编号和 `SchemaMatchesDesignMigrationTest` 的两条检查（版本连续、每个外键的列要是某个索引开头的列） | 一致，但设计 3.2 节的一处 DDL 和检查矛盾：`ix_transactions_related_transaction_id` 写成单列，而 `fk_transactions_related` 是复合外键，检查要求它的两列恰好是某个索引开头的列——Task 3 按检查落成 `(related_transaction_id, ledger_id)`，设计文本随文档同步更正（Task 3 的执行记录） |
| 2 → 4、5 | 用例里交易的资金账户 | **发现一处要改**：FX-I02、FX-I03、FX-I08、FX-I14、TRF-I01、BAL-D01 把信用卡账户 B 当成交易的资金账户，而 F-002 起信用卡不能作为交易的账户（TXN-I18）、信用卡的 `balance` 是空。派 Task 4 之前改成现金账户 A（同币种转账的两条用新夹具 A2），测试用例升到 v0.2；需求规格第 23 条“信用卡的欠款增加实际扣款金额”带着同一个错的前提，产品负责人 2026-12-29 确认改成只对现金账户成立并写明信用卡在 M1 不涉及实际扣款金额（需求规格 v0.2，测试用例对照表第 23 条的引文跟着同步） |

### 整体评审

全部任务完成后，对整条分支做一次评审，结论记在这里。结论填通过、修复后通过或不通过。延后处理的问题同时登记到[测试与验收](../testing/README.md)的遗留问题，并写进 PR 的描述。

| 项目 | 内容 |
|---|---|
| 评审人 | |
| 结论 | |
| 修复的问题 | |
| 搁置的发现及理由 | |
| 延后处理的问题 | |

## 2. 每个任务的执行记录

每个任务一个小节，标题的编号和计划里的一致。写明下面几项，边执行边记。记录多了，每个任务一个文档，在本节登记索引。

### Task 1

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量并做了一处润色
- **时间**：2026-12-29 15:57 到 16:22
- **提交**：`ccea94a`（实现）、`89c7ec8`（评审后删掉一处没用到的局部变量）
- **测试的命令和结果**：实现者：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.currency.*'` 14 条通过，`./gradlew spotlessApply check` 通过。控制者独立重跑 `./gradlew spotlessCheck cleanTest check`：124 个测试类、1421 条、0 失败，结果文件的时间戳确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过
- **评审结果**：通过，没有修复轮。轻微 2 条：CUR-D05 里一个没用到的局部变量（已删）；提交的正文比“一两句”长（内容准确，不改写历史）。实现者提出的四个担心评审逐个核过，都不用改：`ExchangeRate` 不带“是否已保存”的标记是对的（它写走原生的 `upsert`，没有 persist 和 merge 可区分，带标记的话领域类的分支覆盖过不了 90%）；`source` 列映射成 `String` 经 `ddl-auto: validate` 证实没问题；`findAll`、`listAll` 由 Task 7 的 CUR-I03 在接口层钉；CUR-D04 里多的一条断言钉的是列补零的形状，保留
- **和计划不一致的地方及原因**：①提交标题从“建汇率表和币种种子的清单并补币种与折算的基础”改成“建汇率表、补币种种子和折算的基础”（原句措辞不准）；②`ExchangeRate` 没有带“是否已保存”的标记，理由见上；③`ExchangeRateMath` 是静态工具，不装配成 bean，计划里“装配照 `TransactionPolicyDomainService` 的先例”一句对它不适用；④迁移的编号按任务落地的先后重排（见“开工前的核对”）
- **遗留的问题**：无

### Task 2

- **执行人**：子代理（实现者一个、评审者一个、复审者一个），控制者独立重跑全量两次并做了一次实测
- **时间**：2026-12-29 16:22 到 16:58
- **提交**：`a24f617`（实现）、`ca9d461`（评审后的一轮修复）
- **测试的命令和结果**：实现者：`./gradlew test --tests '*currency*' --tests '*ledger*'` 187 条通过，`./gradlew spotlessApply check` 1445 条通过；修复后 1448 条。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check`：1445 条、1448 条，都是 0 失败，结果文件的时间戳确认测试重新执行过
- **评审结果**：一轮修复后通过。重要 2 条：出网网关对“200 但正文为空”会抛 `NullPointerException`、行里缺字段时会悄悄漏出去（设计要求都算解析失败抛网关异常；Task 6 的当场补拉只捕获网关异常，一个 NPE 会把已保存成功的设置请求变成 500）；`findAllActive` 的去重从 Hibernate 的隐式行为改成显式的 `distinct`。轻微 1 条：每日任务里端口的调用在 try 之外，端口抛异常时会抛给调度器。三条都已修并有新用例。评审者推断“不带 `distinct` 会返回重复的账本”，实现者和控制者分别实测都不成立（Hibernate 6 对集合的 fetch join 在对象层去重），`distinct` 只是把仓储的契约写明
- **和计划不一致的地方及原因**：① `ExchangeRateGatewayException` 放 `currency/domain/exception`（计划写在 `currency/infrastructure/client`）——刷新服务和每日任务在应用层要捕获它，架构规则禁止应用层依赖基础设施层；它继承 `RuntimeException` 而不是 `DomainException`，免得被兜成 422；② 没有现成的 `RestClient.Builder` bean（锁文件里没有 `spring-boot-restclient`），`ExchangeConfig` 自己建并设超时；③ `ExchangeRateQueryService.rate` 的两腿走私有的 `leg()`，不在同一个类里调用自己的事务方法；④ 计划外多写的测试：端口实现的单元和集成用例（集成用例证明 `left join fetch` 在没有外层事务时读得到启用的币种）、固定表网关的几条、刷新服务两条、每日任务的端口失败一条、网关的空正文和缺字段两条
- **遗留的问题**：无

### Task 3

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量两次并做了三处小修
- **时间**：2026-12-29 16:57 到 18:11
- **提交**：`10ac3b4`（实现）、`b798428`（评审后控制者的三处小修）
- **测试的命令和结果**：实现者：`./gradlew test --tests '*bookkeeping*' --tests '*MoneyTest*' --tests '*LedgerTest*'` 45 个测试类、722 条通过，`./gradlew spotlessApply check` 通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check`：1483 条、小修后 1484 条，都是 0 失败，结果文件的时间戳（17:55、18:11）确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过
- **评审结果**：通过，没有修复轮。轻微 5 条：①“行为不变”对跨币种转账这个输入不成立——旧的“转账的两个账户币种不一样”检查删了，编排还传同币种等价值的值，两个不同币种账户间的转账会 201 并落一行两腿同币种的值；这是任务排定的次序带来的分支上的中间状态，Task 4 先把转入腿的币种改成转入账户的、Task 5 换成真正的编排，中间不单独发布；②`copyOfBefore` 给实扣包的 `Money` 用了交易的币种（应是账户的币种；副本只用来比引用，不影响结果），Task 4 顺手改；③迁移测试里同币种转账的造数两腿金额不一致（已改）；④`getEnabledCurrencies()` 改用 `LinkedHashSet` 保序之后注释还写着“只读副本”（已改成用 `Collections.unmodifiableSet` 包住，`b798428`）；⑤`Money.multiply` 缺计划要求的 3 位小数的参数行（已补）。实现者提的六处“和任务说明对不上”评审逐条核过，都成立
- **和计划不一致的地方及原因**：① `recordExchangeGainLoss` 多一个 `transactionDate` 参数——`transactions.transaction_date` 非空，计划“产出的接口”和设计 1.4.1 节的表都没给（控制者的任务说明也照抄漏了，实现者发现）；② `ix_transactions_related_transaction_id` 的列从单列改成 `(related_transaction_id, ledger_id)`——`SchemaMatchesDesignMigrationTest` 的 `foreignKeyColumnsAreIndexed`（F-002 的 ACC-D11）要求每个外键的列恰好是某个索引开头的列，设计 3.2 节的单列写法过不了这道检查，复合索引仍以 `related_transaction_id` 打头；③ `Ledger.getEnabledCurrencies()` 的收集器从无序集合改成 `LinkedHashSet`，钉住 `changeSettings`“保留原次序、新启用的追加到末尾”的口径（响应层的输出排序仍由 Task 6 钉）；④ `EnabledCurrency` 是两参构造器加 `attachTo`，任务说明写的三参构造器并不存在；⑤ `TransactionsMigrationTest` 的插行助手补了转账两腿的值（V0018 之后 `ck_transactions_by_type` 要求转账行五列非空，任务说明里“不受影响”不成立）；⑥ `Transaction.change` 对收入支出带两腿值的情形多加一种程序错误（`NullPointerException`，和“转账带实扣”对称）；⑦ 计划外多写的测试：聚合四种程序错误的参数化用例、`LedgerTest` 里“停用再启用、不重复加”一条
- **遗留的问题**：设计 1.4.1 节的签名（损益行工厂的日期）和 3.2 节的 DDL 文本（索引的列）与实现对不上，随文档同步（Task 15）提更正
