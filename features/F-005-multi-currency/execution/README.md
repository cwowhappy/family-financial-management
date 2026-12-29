# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 9 个，共 16 个（2026-12-29 开工） |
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
| 6 | 账本设置的用例 SET-U06、SET-I06、SET-I09 | **发现三处要改**：SET-I06 给币种和账户相同的欧元支出带了实扣金额（设计 2.4 节：同币种不带），改成不带，并把 `baseAmount` 78.00 的算法写进预期（用的是启用欧元时当场补拉的汇率）；SET-I09 的前置里美元账户 C 还在，按需求第 10 条停不了美元，改成“人民币账户上的两笔美元外币消费、没有美元账户”；SET-U06 的第二次调用写的是“对个人账本的路径调改名”，而个人账本没有改名的入口、服务层没有可触发的路径，改成“家庭没有账本时抛 `IllegalStateException`”。派 Task 6 之前改掉（用例 v0.2，`7f1e54f`），条目编号不变 |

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
- **遗留的问题**：设计 1.4.1 节的签名（损益行工厂的日期）和 3.2 节的 DDL 文本（索引的列）与实现对不上——产品负责人 2026-12-29 确认后已按实现更正（设计 v0.2，`a2132fd`），计划不动

### Task 4

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量三次并做了一处注释位置的小修
- **时间**：2026-12-29 18:13 到 19:29
- **提交**：`eec3044`（实现）、`7aed2ae`（评审后的修复轮）、`a7787fd`（复审后控制者的注释位置小修）
- **测试的命令和结果**：实现者按三批先红后绿（FX-D06 三条、FX-I01 到 I10、I13、I15、I16 十三条有失败证据；FX-U05、FX-U06、FX-I11、FX-I12 写在实现之后、没有独立的失败证据，报告里如实写明），`./gradlew spotlessApply check` 通过。控制者三次独立重跑 `./gradlew spotlessCheck cleanTest check`：1520 条、修复后 1524 条、小修后 1524 条，都是 0 失败，结果文件的时间戳（19:02、19:24、19:29）确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过
- **评审结果**：需要修，一轮修复后复审通过。重要 2 条：① 可选布尔的“带了”用了判空，显式传 `false`（如 `recordFee:false`）会被报 `UNEXPECTED`，任务说明写明 `Boolean.TRUE.equals` 才算带了——加了只收 `Boolean` 的重载，补三条 `false` 放行的接口用例（修复前都是 422）；② `record` 和 `update` 的字段集检查逐字重复两份——合成一处的 `rejectUnexpectedFxFields`，Task 5 往里加两个字段时只改一处。轻微 5 条：FX-I15 的显示名改成和断言一致（已改）；实现者自定的边界（同币种的行编辑成外币消费、不带实扣时落默认值，外币消费的行必须有实扣）控制者认可并补了用例钉住（已改）；`TransactionService` 逾千行、建议把汇率解析拆成协作者（留给 Task 5 的结构要求和整条分支的评审）；编辑时换了另一种币种的账户、不带实扣且原来源是手动时，沿用旧的实扣数值、按新账户的币种存——口径没有定义，这次不改、等产品负责人定；削尾零的两处写法重复（留给整条分支的评审）。复审的结论是四条都已解决，新发现一处轻微（合成的方法插在 `checkCurrencyAllowed` 的注释和方法之间），控制者挪回（`a7787fd`）
- **和计划不一致的地方及原因**：① FX-I14 挪到 Task 5（它验的 `toAmount`、`conversionRate` 是 Task 5 的字段）；② 编辑时 `recordFee` 是 `UNEXPECTED`、`settledAmount` 的 `REQUIRED` 只在新建时核、转账带 `restoreAutoRate` 是 `UNEXPECTED`——设计 2.4 节的字段集规则没写到这三种情形，按需求第 25、27 条和设计 1.4.6 节定的，设计文本的更正等产品负责人确认；③ 账户响应到 Task 7 才按币种输出，FX-I02、FX-I03 的余额断言用数值比较；④ `expected-indexes.csv` 加了 `ix_categories_template_id`（计划写“不变”，数据库规范 6.1 要求外键列有索引）；⑤ 手续费的分类和用户选的分类放进同一次 `findAllForUpdate` 加锁（分两次会和分类的合并互相等）；`PresetCategoryLocator` 只有查找和补建两个方法，补建的时机由调用方定；⑥ 转账分支的 `toCurrency` 改成转入账户的币种（Task 3 的同币种等价值在币种不同的两个账户之间会落错币种，Task 5 换成真正的编排）；⑦ `copyOfBefore` 给实扣包的 `Money` 改用原来账户的币种（Task 3 评审的轻微 ②）；⑧ FX-D06 放新建的 `CategoriesTemplateMigrationTest`（计划允许两个位置之一）；`TXN_FX_NOT_EDITABLE` 的枚举值按计划加上、行为留给 Task 5；⑨ 计划的“先写全部测试再实现”改成三批（迁移和链接、新建的编排、编辑）；⑩ FX-I15 的幂等断言按用例原文“逐字段相同”落（重放返回的是存进幂等键的正文，jsonb 会重排键的次序，“逐字节相同”做不到）；FX-I11、FX-I12 的前置先清掉共享测试库里 (USD, CNY, 2026-12-29) 的汇率行，读这一行的用例都在自己的前置里重写；FX-I16 的第三个情形经接口合并、再用仓储物理删来造（合并接口只隐藏、预置分类经接口不能删除）
- **派活前后控制者做的文档更正**：用例里拿信用卡当交易账户的六条改成现金账户 A、A2，账本设置的 SET-U06、SET-I06、SET-I09 三条走不通的场景改掉（用例 v0.2，`81f5677`、`7f1e54f`）；TRF-D02、TRF-D03 的前置里重排之前的 V0017 改成 V0018、跑全部迁移（`1713a16`）；需求第 23 条后半句经产品负责人确认改成只对现金账户成立（需求 v0.2，`e33755e`）；设计 1.4.1 的签名、3.2 的 DDL 和索引、3.1 和 3.3 的 V0019 索引经产品负责人确认按实现更正（设计 v0.2，`a2132fd`）
- **评审后产品负责人确认的六条（2026-12-29，设计升 v0.3）**：转账的“转出→转入”汇率是 `conversionRate`（设计 2.4 的请求表补上，`exchangeRate` 只属于外币消费）；编辑时带 `recordFee` 是 `UNEXPECTED`；`settledAmount` 的 `REQUIRED` 只在新建时核；`restoreAutoRate` 只属于外币消费的编辑、转账带了是 `UNEXPECTED`；可选布尔显式传 `false` 算没带；响应清单补 `feeTransactionId` 和 `toExchangeRate`。另有一条评审挑出的、原来没有口径的边界也定了：编辑时汇率所属的币种对变了（交易的币种或账户的币种改了）按新建的规则重新解析（设计 1.4.6 节；控制者把“账户的币种变了”顺理成章地扩到“交易的币种变了”，同一个道理），用例补 FX-I17 到 FX-I20（用例 v0.3）
- **遗留的问题**：① “币种对变了按新建的规则重新解析”已由 Task 5 修复轮里的补充修复实现（`02d3151`：`resolveExchangeForUpdate` 多收 `pairChanged`，落 FX-I17 到 FX-I20 和 FX-U06 的两行，评审通过），详见 Task 5 一节；手动的转账汇率换不回自动（转账的编辑没有“恢复自动汇率”的入口，产品负责人确认 M1 不做）；② 预置分类被物理删除之后、同一个账本并发记两笔带手续费的账，两次补建撞唯一索引时后一个请求是 500（事务整体回滚、重试自愈；`PresetCategoryLocator` 的类注释写明，窗口很窄）

### Task 5

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量三次并补了一句注释；同一轮里顺带做了 Task 4 的补充修复（收入支出那一侧的“币种对变了”，见 Task 4 一节的遗留 ①）
- **时间**：2026-12-29 19:31 到 20:21
- **提交**：`14c8e00`（实现）、`a7867bc`（评审后的修复轮）、`02d3151`（Task 4 的补充修复）、`85b07f6`（复审后控制者的注释）
- **测试的命令和结果**：实现者按三批做，第二批的第一次集成运行红了六条（其中两条是 `sumByToAccount` 的既有缺陷、一条是编排用 `Money.multiply` 算转入腿的本位币金额算出了美元——都是测试先于实现抓到的真实问题），`./gradlew spotlessApply check` 通过。控制者三次独立重跑 `./gradlew spotlessCheck cleanTest check`：1564 条、修复后 1574 条、注释后 1574 条，都是 0 失败，结果文件的时间戳（19:57、20:17、20:21）确认测试重新执行过
- **评审结果**：需要修，一轮修复后复审通过。重要 1 条：编辑跨币种转账、两个都不带、原来源手动时不认“币种对变了”——设计 1.4.6 节（v0.3）的规则在转账这一侧的漏洞，修复前这种编辑会被 `TXN_AMOUNT_SCALE_EXCEEDED` 整笔拒掉（旧的转入金额换了日元的壳过不了 0 位的检查）；`resolveTransferForUpdate` 多收 `pairChanged`，变了按日期重取交叉汇率、转入金额回默认值、来源改自动，补三条“两个都不带”的用例。轻微 6 条：同向编辑换了转入账户或改日期时损益行要跟着走（实现者报告里的读法是对的，控制者任务说明的字面“它自己的”写错了，已更正说明；修复轮把联动的条件扩成金额、账户、日期、成员任一不同，并补用例钉住）、`FxGainLossLinker` 补并发补建 500 的注释、集成测试的类注释点明共享汇率行的依赖、`orElseThrow` 带说明、`resolveTransferForUpdate` 两个“都不带”的分支零测试（并入重要那一条）、TRF-D03 用真实聚合造数（偏离说明、接受）。Task 4 的补充修复是第一次评审：通过，一条轻微（注释）由控制者补（`85b07f6`）
- **和计划不一致的地方及原因**：① `JpaTransactions.sumByToAccount` 的合计列从 `amount` 改成 `toAmount`——V0018 之后转账行的转入腿金额在 `to_amount`，Task 3 没改到这一列，跨币种转账时转入账户的余额会按转出腿的数额加错（TRF-I02 的 513.89 逼出来的；评审核过别的读转入腿金额的地方没有漏）；② 请求加 `toAmount` 和 `conversionRate` 两个字段（计划只写了 `toAmount`）；转账请求的汇率字段是 `conversionRate`、带 `exchangeRate` 是 `UNEXPECTED`（设计 2.4 节 v0.3）；③ 响应加六个字段（计划写五个，多 `toExchangeRate`）；④ 方向变了是删旧建新，不是“换类型”（`change` 不让改类型）；⑤ `recordExchangeGainLoss` 带 `transactionDate`；⑥ 新增仓储方法 `findByLedgerIdAndRelatedTransactionId`（计划没列；`order by … limit 1` 防数据异常时的多行）；⑦ 结构：转账的解析拆成私有记录 `ResolvedTransfer` 加三个私有方法（新建和编辑共用），损益行的联动独立成 `bookkeeping/application/FxGainLossLinker`（计划都写在 `TransactionService` 里；`TransactionService` 在 Task 4 之后已逾千行）；⑧ FX-I14 按逐字段各发一次钉住；⑨ TRF-I09 ③ 的期望文本自相矛盾（“换成支出”），按需求第 35 条实现为换成收入，用例已更正（`67c021a`）；⑩ 三批做（计划是先写全部测试再实现），`FxSettlementDomainServiceTest`、BAL-D01、BAL-D02、TRF-D03、TRF-D04 没有独立的红（钉的是已落地的行为）；⑪ TRF-D03 的造数用真实聚合而不是自己写 SQL（更不容易插出过不了约束的行）；⑫ TRF-I12 的合并目标是同为收入类的“工资收入”（合并接口要求类型一致，用例造法里照搬的“餐饮”是支出类）
- **遗留的问题**：手动的转账汇率换不回自动（转账的编辑没有“恢复自动汇率”的入口，产品负责人确认 M1 不做，记进测试与验收的遗留）；并发两次补建撞唯一索引的 500 同 Task 4（注释已写明）

### Task 6

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量两次、补了一处日志并标注了 F-004 的用例
- **时间**：2026-12-29 20:25 到 21:05
- **提交**：`7a3636b`（实现）、`c0bbaf3`（评审后控制者的日志小修）
- **测试的命令和结果**：实现者按三批先红后绿（审计约束、聚合与编排与接口两批有失败证据；改名联动那批是先实现后核，报告里如实写明），`./gradlew test --tests '*ledger*' --tests '*account*' --tests '*bookkeeping*' --tests '*family*' --tests '*currency*'` 1603 条通过，`./gradlew spotlessApply check` 通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check`：1603 条、1603 条，都是 0 失败，结果文件的时间戳（20:57、21:03）确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过
- **评审结果**：通过，没有修复轮。实现者自作主的两处偏离评审对着架构规则、`JsonConfig`、`GlobalExceptionHandler` 和先例逐条核过，都成立（见下面 ②③）。评审者替控制者排除的几处疑虑：锁的次序是家庭行在前、账本行在后，`LedgerSelectionService` 全类没有账本行的锁，不成环；家庭名和账本名的上限都是 20 个码点，不存在“家庭行已保存、账本改名失败”的半程；`DomainException` 是运行时异常，`TransactionTemplate` 原样重抛，不会被包成别的东西；SET-C01 的“首尾相接”断言对取回次序不敏感，评审者按四种次序和“丢失更新”的实现各推了一遍，能抓到丢失更新、不误报。轻微 4 条：① 补拉失败的 WARN 不带账本的标识，多个账本同时补拉时定位不到（控制者已补，`c0bbaf3`）；② 控制器只设 `consumes`、不设 `produces`，和全库的写法一致，不改；③ 编排的单元测试里事务模板的替身是内联执行的，“补拉在提交之后”的次序在单元层观察不到（集成层的 SET-I06 用到当场补拉的汇率，间接钉住）；④ 偏离 ③ 的两个代价实现者已披露（见下）
- **和计划不一致的地方及原因**：① `changeSettings` 和 `recordLedgerSettingsChanged` 多收 `ClientInfo`（审计要记客户端的地址，计划“产出的接口”的签名漏了）；② 审计的正文经新增的端口 `account/application/AuditDetailSerializer`（实现 `account/infrastructure/JacksonAuditDetailSerializer`）序列化，不在应用层注入 `ObjectMapper`——架构规则禁止应用层依赖 `tools.jackson..`，照 `IdempotencyGateway`、`JacksonRequestFingerprint` 的先例把 Jackson 留在基础设施层；③ 币种代码的格式检查落在 `LedgerSettingsService` 的第一道检查，不在请求对象的元素上标 `@Pattern`——Spring 把容器元素的约束违例报成带下标的字段（`enabledCurrencies[1]`），SET-I04 要的是 `enabledCurrencies`，统一它的映射要动 `shared/api/GlobalExceptionHandler`（F-005“不动的东西”锁死 `shared`）；代价是契约里 `items` 没有 `pattern`、一次请求里多处违例只报格式这一条；④ 检查的次序定成字典 → 本位币在清单里 → 没有账户在用（计划写的是在用在前、字典在后）；⑤ 事务边界用注入的 `TransactionTemplate` 划、不用 `@Transactional` 加 `afterCommit`（提交后的补拉和事务在同一个方法里，次序一眼可见；`renameFamilyLedger` 标 `@Transactional` 加入调用方的事务）；⑥ `LedgerSettingsException` 加了带明细的构造（`SET_CURRENCY_IN_USE` 的明细要用，Task 3 的类只有不带明细的）；⑦ SET-I11 的契约断言（请求对象恰好只有 `enabledCurrencies`）放在新建的 `LedgerSettingsEndpointsIntegrationTest`，不在 `FamilyEndpointsIntegrationTest`；⑧ SET-U06 的第二次按更正后的用例（v0.2）是“家庭没有账本时抛 `IllegalStateException`”；⑨ SET-I07 两次 `PUT` 之间把 `TestClock` 往前拨一分钟（固定时钟下两条审计同刻、取回次序不稳）；SET-C01 的断言写成对次序不敏感的形状；⑩ 计划列为要改的 `SchemaMatchesDesignMigrationTest` 本身没改，只改了 `expected-columns.csv`（表数、外键、索引都不变）；⑪ 计划里“标注 F-004 用例表的 FAM-I17”由控制者做：F-004 的测试用例升 v0.4，预期格里标注新预期，原有文字保留
- **派活前后控制者做的文档更正**：用例 SET-U06、SET-I06、SET-I09 三条走不通的场景改掉（用例 v0.2，`7f1e54f`，见“开工前的核对”）
- **遗留的问题**：① 偏离 ③ 要在设计 2.2 节补一句（币种代码的格式在应用服务核、契约里没有 `pattern`），已确认的设计文本等产品负责人同意再改；② F-004 需求规格补充说明第 28 条“改家庭名称不带动家庭账本的名称”随 F-005 的需求第 7 条作废，同属等产品负责人确认的那批更正

### Task 7

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑全量两次并做了四处小修
- **时间**：2026-12-29 21:07 到 21:42
- **提交**：`443de23`（实现）、`657b365`（评审后控制者的小修）
- **测试的命令和结果**：实现者按三批做（第一批两个接口的用例先红：10 条里 6 条是 404；第二批编译错，新的依赖和签名还不存在；第三批 CUR-I09、CUR-I10 依赖 Task 6 的补拉，随实现一起落、没有单独的红），`./gradlew spotlessCheck check` 1623 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check`：1623 条、1623 条，都是 0 失败，结果文件的时间戳（21:26、21:41）确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过
- **评审结果**：通过，没有修复轮。重要 1 条：用例 CUR-I05 的前置和期望与 Task 6 落地的补拉窗口矛盾——用例假定启用美元只写入 12-29 一行、查 12-28 会用 12-25 的行顶替，而启用的当场补拉写入今天 −3 到今天的四行（设计 1.3 节第 4 步、5.1 节），查 12-28 会命中当天的行；这是用例的问题，不是这次提交的缺陷，实现者为了对上旧用例直接造了表状态。控制者更正用例（v0.4）：另插的那一行改到补拉窗口之前的 12-20，三次查询改成 12-21、12-31、12-19，三个要点的落点不变；测试跟着改成走设置接口启用（真实的补拉），并加一条“窗口内的 12-28 命中当天的行”的断言（`657b365`）。轻微 6 条：① `AccountListResponse` 的注释没提本位币口径（控制者已补）；② BAL-U02 的夹具比用例少了日元账户 D、合计是 4600.01（控制者已补上 D，5032.01）；③ `AccountResponse.of` 对字典里查不到的小数位会空指针，而不是带说明的异常（实际不可达：字典由迁移预置、账户只能持有启用清单里的币种；接受）；④ `ExchangeRateBasis` 用同名的 `valueOf` 映射内部的 `RateBasis`（将来加取值没跟上是运行时异常，响亮但晚；三个取值被 CUR-I04 到 I06 钉住，接受）；⑤ 负数的信用卡欠款乘真实汇率没有样本（用例没要求，接受）；⑥ 新元这类表外币种启用后补拉失败只记 WARN，没有直接的用例（和设计 5.5 节一致，留给手工验收）。评审核实了几处疑虑：控制器不标 `@Validated` 时参数校验照旧生效（Spring 7 内建方法校验，`GlobalExceptionHandler` 有处理，CUR-I07 四行真实跑绿）；两个新的集成类在 `@BeforeEach` 清整张汇率表不影响别的类（测试串行，读汇率的用例都在自己的前置里写行）；`update` 提前取一次账本，行为不变、查询次数反而少一次。实现者报告里“与任务说明对不上”六条评审逐条裁决，都成立
- **和计划不一致的地方及原因**：① 汇率查询的编排（判账本可读、核两个币种在启用清单里、取汇率）放在应用层 `ledger/application/LedgerExchangeRateService.query`，控制器只转手——计划和设计 2.3 节写的是控制器直接做，业务规则不该在接口层；设计 2.3 节那句随文档同步更正；② `basis` 用新建的响应枚举 `ledger/application/dto/ExchangeRateBasis`（三个取值），不给 `currency.application.RateBasis` 加 `NONE`（它的注释写明取不到用空值表示，Task 2 的契约）；③ 控制器不标 `@Validated`（现有控制器都不标，Spring 7 对控制器方法的参数内建校验）；④ `convert` 多收本位币的小数位（任务说明的签名漏了，折算要按它舍入）；`update` 里取账本提到方法开头，币种核对和响应共用；⑤ CUR-I05 的用例更正（见评审结果）；⑥ 余额折算的集成用例新建 `bookkeeping/AccountBalanceConversionIntegrationTest`（计划给了两个落点，`AccountEndpointsIntegrationTest` 已逾 1700 行）；⑦ 用例 README 第 3 章给 ACT-I50 补的那一行（3、4 位小数的额度过 DTO、被应用服务的 `ACT_AMOUNT_SCALE_EXCEEDED` 拦）计划没有排进任何任务，由控制者补进 `createWithOverPrecisionAmountsIsRejected`；⑧ 两个新的集成类在 `@BeforeEach` 清整张汇率表（照 `ExchangeRatesMigrationTest` 的做法）；⑨ 第三批没有独立的红；⑩ `AccountResponse.of` 内外各算一次余额（合并要破任务说明定死的签名，纯函数不查库，接受）
- **派活前后控制者做的文档更正**：CUR-I05 的前置和日期（用例 v0.4，`ae1ef40`）
- **遗留的问题**：设计 2.3 节“控制器先判、再核、再调”那句要改成编排在应用层（已确认的设计文本，随文档同步任务提给产品负责人）；评审的轻微 ③④⑤⑥ 接受不改

### Task 8

- **执行人**：子代理（实现者一个；核对没有发现要改的地方，不派评审），控制者独立重跑过同一份代码的全量（Task 7 的小修之后，1623 条）并顺手改了一处类注释
- **时间**：2026-12-29 21:45 到 21:54
- **提交**：无（核对全部通过，没有需要提交的改动）；`7b2fb30`（控制者改契约清单的类注释）
- **测试的命令和结果**：`./gradlew cleanTest spotlessCheck check jacocoTestReport` 一次通过：143 个测试类、1623 条、0 失败、0 跳过，结果文件的时间戳（21:48）确认测试重新执行过。契约：端点清单 54 条（基线 `dcb8b13` 是 51，F-005 加的是账本设置、币种清单、汇率查询三条），`openapi.json` 43 个路径、55 个操作（清单加健康检查），`exportOpenApi` 重新导出后没有漂移；对 `dcb8b13` 的 diff 八类改动都归到 F-005 的设计条目（账户响应的两个折算字段、合计的未折算名单、账本设置的请求对象、币种清单、汇率查询的响应、记账请求的七个字段、交易响应的九个字段和 `source` 枚举的 `FX_GAIN_LOSS`、三条新路径）。领域类分支覆盖率：25 个有分支的类全部不低于 90%——`MemberProfile` 95.8%（23/24）、`Account` 96.7%（58/60）、`TransactionPolicyDomainService` 98.6%（73/74），其余 22 个都是 100%（F-005 新增的 `ExchangeRateMath`、`FxSettlementDomainService` 和改动过的 `Ledger`、`Money` 都在内）。违时的取时调用：F-005 新增或改过的 61 个测试文件里命中 88 处，落在 F-005 改动行上的 17 处里 16 处是 `Instant.now(clock)`（注入的测试时钟）、1 处是基线就有的表达式挪了行号；其余 71 处是 F-002、F-003 以来的存量写法（迁移夹具用 `OffsetDateTime.now(ZoneOffset.UTC)` 造元数据的时间戳、`CategoriesMigrationTest` 一处无参的 `Instant.now()`、一处等锁轮询的 `System.nanoTime()`），不是 F-005 引入
- **评审结果**：没有改动，不派评审
- **和计划不一致的地方及原因**：无。控制者的任务说明里把操作总数写成“Task 7 之后 56”，实际是 55，实现者对着 HEAD 核对时指出
- **遗留的问题**：① `OpenApiContractTest` 的类注释里 F-001 到 F-004 的逐 feature 数字相加是 55（F-003 的“7 个”把 F-002 已计入的分类列表又算了一次，F-004 合并前就这样），`@DisplayName` 的 54 是对的——控制者已改措辞（`7b2fb30`，只改注释）；② 存量测试里拿系统时钟造元数据时间戳的 71 处（断言不依赖时刻）留给以后单独的小任务，不混进这个 feature 的提交

### Task 9

- **执行人**：子代理（实现者一个、评审者一个），控制者独立重跑了前端的六项检查
- **时间**：2026-12-29 21:56 到 22:26
- **提交**：`cf9b096`
- **测试的命令和结果**：实现者先红后绿（19 条失败加两个导入失败的证据），七项检查通过。控制者独立重跑 `pnpm gen:api:check`、`format:check`、`lint`、`typecheck`、`test`、`build`：退出码都是 0，82 个测试文件、544 条（基线 81 个文件、521 条，多 23 条），`next build` 成功，生成的类型和契约一致。真实运行的应用里核对过：只启用人民币时输入 "100.500" 提示“人民币最多 2 位小数”，启用日元后选日元输入 "100.5" 提示“日元最多 0 位小数”、"-1000" 通过，下拉里没有未启用的币种
- **评审结果**：通过，没有修复轮。两处偏离评审核实后接受：① 币种字典（模块级的 `known`）的写入点从任务说明定的 `useEffect` 挪进取数函数 `fetchCurrencies`——`useEffect` 晚一拍（实现者在真实应用里复现：清单到手后第一次点保存还是回落的文案“金额最多 2 位小数”），在 queryFn 返回前同步写，读到数据的渲染必然读到字典；评审核了同一键的并发、窗口聚焦重取（全局关着）、缓存回收后的重取、多个组件同时调、服务端渲染（`useQuery` 不在服务端取数，`known` 恒为空）都没有问题，`useSyncExternalStore` 或从数据派生的写法没有额外收益（`formatWithCurrency` 是 `lib/` 的纯函数，需要同步的全局源）；② 任务说明里补充测试的期望值 "1.23456" 按 HALF_UP 改成 "1.2346"（任务说明自己写错了，用例表没有这一行）。轻微 5 条：① 报告里的用例数算错（基线写成 529、净增写成 15，以控制者的运行为准）；② `lib/format-amount.ts` 依赖 `features/currency/api`——`lib/` 第一次反向依赖 `features/`，规范没有明文禁止、没有环，留给文档同步写明（或把币种字典下沉到 `lib/`）；③ `TRANSACTION_FIELDS` 白名单新补的五个字段在 Task 10、11 补上输入框之前，以它们为 `field` 的明细会落到不存在的输入框下、页面上不可见——现状没有触发路径，Task 10、11 落地后消除；④ 两个账户页面测试没有替身 `apiClient.get`，jsdom 里会真实发一次失败的取数（静默、不影响断言），留给 Task 10 顺手补；⑤ 期初余额的 `Form.Item` 没有 `validateFirst`（基线就没有），多条规则同时不过时会显示两条提示，和交易表单的单条口径略不一致，不强制
- **和计划不一致的地方及原因**：① `pnpm gen:api` 生成的类型名是 `CurrencyListResponse`（计划写成 `CurrenciesResponse`，笔误）；② `amountRules()` 和它的两个助手从 `TransactionFields.tsx` 挪进 `lib/amount-rules.ts`，工厂落在那里（规范 4.5 第 4 条“规则只有一份”），三个表单的调用点不动；③ 工厂多一个 `signed` 开关（期初余额可负、不带“大于 0”那条），账户表单只取工厂的第 2 到 4 条；④ `formatMoney` 不做（`formatAmount` 传 `decimals` 就是它，设计 4.9 节的出入随文档同步更正）；⑤ `formatWithCurrency` 里“外币”写死 `!== "CNY"`（决策 07，注释写明更换本位币时要改成读账本）；⑥ 币种字典的写入点在 queryFn（见评审结果）；⑦ 测试的替身落在 `@/lib/api-client` 这一层（`apiClient.get`），不是任务说明写的替身 `features/currency/api`——`decimalsOf` 是模块级的同步读，替掉整个模块就测不到“清单到手写字典”这一段；⑧ 账户表单期初余额原来那整句文案拆成三条分开报（WEB-U64 只钉第三句）；⑨ 文案里的数字按 WEB-U58 用阿拉伯数字（“金额最多 2 位小数”），`RecordTransactionForm.test.tsx` 的一个期望字串跟着改（F-002 用例表里 WEB-U06 的文案随文档同步更正）；⑩ 夹具和六个页面测试只补了类型要求的新字段，没改行为断言
- **遗留的问题**：`lib/` 对 `features/` 的依赖方向要写进规范（文档同步任务的提案）；F-002 用例表里 WEB-U06 的文案更正（同上）
