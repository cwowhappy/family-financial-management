# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 14 个，共 17 个 |
| 提交的范围 | 分支 `feature/f-002-accounts-and-entries`，从 `main` 的 `0fe7fd7` 之后起 |
| PR | 还没有，开发完成后开 |

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后选定）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。每个任务的记录写明执行人是实现它的子代理、评审的结果、和计划不一致的地方。

开工前对着代码核对计划时改过计划两处：两个期望值的 CSV 在 `src/test/resources/schema/`，不是按“测试把 main 换成 test”推出来的位置；实体不用 `@PrePersist`、`@PreUpdate` 取时间，但这两个回调和 `@PostLoad` 仍然照 `Session` 的写法补“已保存”的标记。技术设计里分类快照带的标记改成只有“本金往来”一个，和计划的签名一致。

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 3、5、6 | `Account.create(…, sortOrder, …, terms, createdBy, now)`、`defaultIconKey`、带 `now` 的修改方法、`AccountRepository.save`、`findById`、`findAllByLedgerId` | 一致。Task 3 在同一个仓储接口上加两个加锁的查询；Task 5 调聚合的方法，Task 6 的测试支撑直接用聚合加仓储造账户 |
| 2 → 3、5、6、7 | `Transaction.record`、`transfer`、`change(…, now)`、`delete`、`TransactionRepository` 的四个方法、`AccountSnapshot`、`CategorySnapshot`、`TransactionPolicyDomainService.checkForRecord`、`checkForChange`、`LedgerDates.today`、`CurrencyQueryService.decimalsOf` | 一致。Task 3 在仓储接口上加三个查询和分页；小数位由 Task 6 的应用服务查了传给领域服务 |
| 2、7 ↔ 分类 | `CategoryRepository.findByLedgerIdAndId`（Task 2）、`findAllByLedgerIdAndStatus`（Task 7）及实现 | 一致。两个方法分两次加在同一个接口上 |
| 3 → 5、6、7 | `findAllForUpdate`、`findByIdForUpdate`、`summarizeByAccount`、`findLastRecorded`、`findAllByLedgerId(…, Pageable)`、`TransactionSums`、`RecordedRefs`、`AccountBalanceDomainService` 的四个方法 | 一致。Task 5 取“受影响的交易最多 5 条”时如果分页查询的排序方向不方便，允许加一个只读的查询 |
| 4 → 6、8 | `IdempotencyGateway.tryReserve`、`findStored`、`storeResponse`、`deleteOlderThan`、`StoredResponse`、`RequestFingerprint.of(method, path, body)` | 一致。Task 8 给 `deleteOlderThan` 加 `limit`（按批删），届时改接口和适配器 |
| 5 → 6、7、8 | `AccountService`、`AccountResponse`、`CreateAccountRequest`、`UpdateAccountRequest`、`TestAccounts.createAccount` | 一致。Task 6 不调 `AccountService`，同一个模块里直接用仓储 |
| 6 → 7、8 | `TransactionService`、`TransactionResponse`、`RecordTransactionRequest`、`TestAccounts.recordIncome`、`recordExpense`、`transfer` | 一致。响应里的账户名和分类名要按标识批量取，需要的话给仓储加只读方法 |
| 1、2、4 的建表 | `V0009` 到 `V0011`、两个期望值的 CSV、`SchemaMatchesDesignMigrationTest` 的表和外键清单 | 一致。序号和开发的先后一致；每张表都在对应实体出现的那个任务里建（`ddl-auto: validate`）；类注释里表的数量依次是十张、十一张、十二张 |
| 2、3 ↔ 9 | `config/DomainConfig` | 一致。Task 2、3 各追加一个领域服务的装配；Task 9 不动它 |
| 5、6、7、9 ↔ 接口契约 | `OpenApiContractTest` 的清单和 `@DisplayName`、`services/api/openapi.json` | 一致。三个任务分别加 6、5、2 个接口，都在同一个任务里重新导出；Task 9 核对一共 23 个（F-001 的 10 个加这个 feature 的 13 个；开工前核对时写的 13 是旧数，执行 Task 5 时更正） |
| 9 ↔ 1、2 | 实体取时间的写法 | 一致。新实体一开始就不存时钟；Task 9 把 F-001 的五个实体改成同样的写法，并去掉权限判定和账本详情里多余的两次查询，`LedgerService.getLedger(ledgerId)` 不动（Task 5 用它取启用的币种） |
| 9 → 10 | `services/api/openapi.json` 定稿 | 一致。Task 10 之后才生成前端的类型 |
| 10 → 11、12、13、14 | `formatAmount`、`todayInLedgerZone`、`ACCOUNT_ICONS`、`defaultIconFor`、`types.gen.ts` | 一致 |
| 11 → 12 | `features/accounts/api.ts`、账户列表的组件 | 执行时调整：Task 11 没有客户端取数，`api.ts` 由 Task 12 新建；账户列表一行的渲染由 Task 12 抽成共用的行组件 |
| 12 ↔ 13 | `features/app-shell/components/AppShell.tsx` 的导航 | 一致。只在 Task 13 改（两个页面到那时才都有） |
| 13 → 14、15 | `features/transactions/api.ts`、`TransactionForm`（编辑已有的一笔）、`apiClient` 带请求头的参数 | 一致。记一笔的表单在 Task 14 另写，不和编辑共用一个组件。执行时补充：Task 13 把两个下拉、选项的组装和金额、日期的校验规则放进 `TransactionFields.tsx`，金额的校验规则抽到 `src/lib/amount-rules.ts`，Task 14 的记一笔表单复用 |
| 15 ↔ F-001 的端到端 | `apps/web/e2e/support.ts` | 一致。只加两个辅助方法，不改已有的 |

核对中没有发现签名对不上的地方；上面写明的两处（`deleteOlderThan` 的 `limit`、批量取账户和分类的只读方法）是有意留到后面的任务里加的。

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

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 11:09 到 11:47（实现到 11:39，评审到 11:46，控制者核对到 11:47）
- **提交**：`235d03a`、`2eea68b`（按裁定改签名的那一次）；计划和设计的同步在 `71062d6`
- **测试的命令和结果**：`./gradlew test --tests '*AccountTest' --tests '*CreditTermsTest'` 先因为类不存在编译失败，实现后 49 个全过（35 个和 14 个）；`./gradlew test --tests '*AccountsMigrationTest'` 先因为装配不上 `AccountRepository` 失败，实现仓储后 11 个全过；`./gradlew spotlessApply check` 通过。评审之后控制者用 `./gradlew cleanTest check` 重跑了一遍（确认测试是重新执行的，不是取的上一次的结果）：全量 504 个测试，0 失败，0 跳过，结果记在 11:47；覆盖率的底线检查通过
- **评审结果**：通过，一轮。评审者对照任务说明核对了文件清单、每个方法的签名、迁移和实体映射的每一列、测试和用例编号的对应，也核对了改动之外的两处先例（领域层引用 `org.hibernate.annotations` 在架构规则里是放行的；仓储实现包事务模板和 `CategoryRepositoryImpl` 的做法一致）。轻微 3 条，都搁置到整条分支评审：① `Account.checkTerms` 和 `CreditTerms.of` 各有一份“三项 `REQUIRED`”的明细，形状相同、文案略有差异，可以合成一处；② `changeOpening` 在“已归档、但传入的值和原来一样”时会更新修改时间，`archive`、`unarchive` 的空操作不更新，同一个聚合里有两种约定（ACT-U11a 断言的是前者，是有意的）；③ ACT-U01 的字句是“期初日期是今天”，测试传的是固定的期初日期（`create` 的签名里没有“今天”，断言的实质不变）
- **和计划不一致的地方及原因**：
  1. `Account.changeTypeAndCurrency` 多一个参数 `CreditTerms terms`。计划和设计原来的签名没有它，改成信用卡时条款无处传入，而 ACT-U06、ACT-I30 要求改完的账户带着传入的条款。实现者按原签名做了第一版（条款由调用方随后用 `updateDetails` 补），控制者裁定改成现在这样，计划和设计跟着改了
  2. 设计 3.2 节补了 `ix_accounts_currency_code`。数据库规范 6.1 要求外键列都有索引，`SchemaMatchesDesignMigrationTest` 会检查，设计原来漏了这一个
  3. `SchemaMatchesDesignMigrationTest` 多改了两处（计划只列了表和外键的清单）：类型名转换补上 `smallint` 和带精度的 `numeric(p,s)`，读 CSV 时识别双引号里的逗号。`accounts` 是第一张有这两种类型的表，不改核对不过；旧行为不变
  4. `AccountsMigrationTest` 多一个仓储读写链路的用例（保存的新增和更新两个分支、账本隔离、排序、不含已归档的）。计划要求仓储“跑到通过”，没有对应的用例编号，照 `CategoriesMigrationTest` 的先例补的
  5. 计划写的是 `AccountTest` 覆盖 ACT-U01 到 ACT-U13，其中 U12、U13 测的是 `AccountBalanceDomainService`，计划 Task 3 里另有它的测试类。实际覆盖 U01 到 U11a，计划已更正
  6. 条款缺项的明细（每项 `REQUIRED`）由 `CreditTerms.of` 抛出，`Account.create`、`updateDetails` 在条款整个没传时抛同样的三项；计划写的是由 `Account.create` 判。另外“不是信用卡却带了条款”的明细码 `UNEXPECTED` 是实现者定的（用例只要求带对应的字段），评审认为可以接受
- **遗留的问题**：评审搁置的 3 条轻微的。`UNEXPECTED` 这个明细码在接口契约的明细码里还没有登记，Task 5 做账户接口时一并处理

### Task 2

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 11:50 到 12:25（实现到 12:07，评审到 12:14，修复到 12:17，复核到 12:21）
- **提交**：`e99e12d`（实现）；评审后的修复 `fb1a9d2`、`598cf0e`、`d0b1c48`，格式化 `142e36d`
- **测试的命令和结果**：`./gradlew test --tests '*bookkeeping*' --tests '*currency*'` 通过（五个新测试类 59 个用例）；`./gradlew spotlessApply check` 通过。评审前后控制者各用 `./gradlew cleanTest check` 重跑了一遍：实现之后 565 个，修复之后 570 个，都是 0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：修复后通过，修复一轮之后复核通过。评审者对照任务说明核对了文件清单、每个签名、迁移的 19 列和约束、测试和用例编号的对应，也对着规格核了来源九个取值的含义。重要 1 条：`TransactionPolicyDomainService` 在交易带着转入账户或分类、而调用方传的快照是空的时候，把这个引用的检查整段跳过（账本归属、能不能用、币种、期初日期都不查），调用方漏取快照不会有任何信号。修成四个方向的判空（缺了或传多了都抛 `NullPointerException`，两个入口都受保护），加了四个用例。轻微 2 条，都已修：`change` 对已删除的交易照样生效，加了守卫（抛 `IllegalStateException`）；`CategorySetupServiceTest` 的替身用全限定的类名，改成 import。实现者自己定的几处评审都认可：来源的九个枚举名；编辑时“带了不该带的字段”在聚合里拦（`VALIDATION_FAILED`，明细码 `UNEXPECTED`）；工厂方法收到不合适的类型时抛 `IllegalArgumentException`（调用方的程序错误）；`Currency` 只映射四个列；`delete` 幂等
- **和计划不一致的地方及原因**：
  1. `Transaction.change` 多一个参数 `TransactionType type`，和原来的类型相同才继续，不同抛 `TXN_TYPE_IMMUTABLE`。计划原来的签名没有它，而 TXN-U07、TXN-I44 要求类型变了要拦，接口上 `PUT` 的请求体带 `type`。计划和设计已跟着改
  2. 用例 TXN-U03 最后一行的期望值原来写 16.44，按 `HALF_UP` 算是 16.45（12.34 × 1.333 = 16.44922），用例已更正
  3. “有没有交易”（`existsByAccount`）和“最早的一笔”（`findEarliestTransactionDate`）都是转出或转入都算。计划没有写明；需求规格对期初日期的口径是“记到这个账户的交易（转账是两个账户）”，币种的锁定同理。计划的注释已补上
  4. 领域服务抛的是六个错误码，`TransactionErrorCode` 按设计 2.3 节列全八个。计划注释里写的“七个”已更正
  5. 来源的九个取值规格里只有中文名，枚举名是实现者定的，评审逐个对过规格：手动 `MANUAL`、周期账单 `RECURRING_BILL`、收益入账 `INVESTMENT_INCOME`、保费入账 `INSURANCE_PREMIUM`、贷款登记 `LOAN_REGISTRATION`、借款登记 `BORROWING_REGISTRATION`、导入 `IMPORT`、跨账本往来 `CROSS_LEDGER`、对冲还贷 `LOAN_REPAYMENT_OFFSET`。这些名字是接口里 `source` 的值和数据库检查约束里的值，Task 16 同步文档时写进技术设计
  6. 计划只列了 `CategoryRepository` 和它的实现；测试 `CategorySetupServiceTest` 里实现这个接口的替身也要补新方法，一并改了
  7. 数据层用例 TXN-D03 里 `type` 是 `REFUND` 的一行必然同时违反两条检查约束（`ck_transactions_type` 和 `ck_transactions_by_type`），数据库先报哪条没有保证，测试断言的是这两条里的任意一条
- **遗留的问题**：没有。账户、分类、交易三个迁移测试类里造数的辅助方法是各自类内私有的复写，Task 4、Task 8 还要连库造数，到时候再看要不要抽到测试的公共支撑里

### Task 3

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 12:21 到 12:45（实现到 12:33，评审到 12:38，打磨到 12:41）
- **提交**：`7d67d89`（实现）；评审后的打磨 `97a5010`、`7bf87ba`，格式化 `477c2ae`
- **测试的命令和结果**：`./gradlew test --tests '*bookkeeping*'` 通过（149 个，其中三个新测试类 18 个）；`./gradlew spotlessApply check` 通过。评审前后控制者各用 `./gradlew cleanTest check` 重跑了一遍：实现之后和打磨之后都是 588 个，0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：通过，一轮。评审者对照任务说明核对了文件清单、签名、每条用例的期望值（逐个重算），也实查了架构规则，确认下面第一处不一致属实。轻微 5 条，其中 3 条已在打磨里处理：`AccountBalanceDomainService` 少了 `final`；锁测试里查 `pg_stat_activity` 的断言是单次快照，很慢的运行器上可能误报，改成最多 3 秒的轮询，`finally` 里的断言也不再盖掉原始的异常；流水列表的两条查询条件重复，提成一个常量。另外 2 条记在“遗留的问题”里
- **和计划不一致的地方及原因**：
  1. 流水列表的返回类型从 `Page<Transaction>`、参数 `Pageable` 改成领域自己的 `TransactionPage(items, total)` 和 `int page, int pageSize`（页码从 0 起）。计划把 Spring Data 的类型放进了领域层的仓储接口，而架构规则禁止领域层依赖 `org.springframework..`，同时又要求仓储的接口留在领域层，照原签名写检查过不了。多出一个文件 `TransactionPage.java`。计划已更正。后面两个任务要注意：Task 5 取“受影响的交易最多 5 条”要自己加一个按日期正序的只读查询（这个查询的排序固定是倒序）；Task 6 把接口上从 1 起的页码换成从 0 起，并在应用服务里限制每页条数的上限
  2. `summarizeByAccount` 的结果里恰好是问到的账户，没有交易的账户四项全是 0（不是只含有交易的）。ACT-D08 要求没问的账户不在结果里，全 0 让拼余额的调用方不用补缺。实际是两条分组查询（转出侧、转入侧各一条），JPQL 没有 union；账户再多也是固定两条，不逐个账户查。计划已补上这一句
  3. 这是仓库里第一次用悲观锁。查清了这个版本（Hibernate 7.4）的实际行为：`@Lock(PESSIMISTIC_WRITE)` 发到 PostgreSQL 的是 `for no key update`，挡得住同一行上的并发修改和同一把锁；没有事务时调用抛 `InvalidDataAccessApiUsageException`。计划里说的“先例”只是注解加在方法声明上的写法（`JpaLedgers` 的 `@EntityGraph`），不是锁，计划已更正
  4. `findLastRecorded` 用了 HQL 的 `limit 1`（Hibernate 6 起支持，换别的 JPA 实现才要改）；可空参数 `:accountId is null or …` 在这个版本上直接可用，没有拆成两个查询
- **遗留的问题**：`page`、`pageSize` 在领域层没有约束（负数由 Spring Data 抛参数异常，没有上限），Task 6 在应用服务里限制。账户、分类、交易、查询、行锁几个测试类各自私有一份造数的辅助方法，到抽测试公共件的时候合并

### Task 4

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审后的三处小改由控制者直接做
- **时间**：2026-12-27 12:45 到 13:05（实现到 12:52，评审到 12:58，打磨到 13:02）
- **提交**：`d2945a3`（实现）；评审后的打磨 `2cd1061`、`1acbba5`
- **测试的命令和结果**：`./gradlew test --tests '*Idempotency*' --tests '*RequestFingerprint*'` 通过（三个新测试类 17 个）；`./gradlew spotlessApply check` 通过。评审前后控制者各用 `./gradlew cleanTest check` 重跑了一遍：实现之后和打磨之后都是 605 个，0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：通过，一轮。评审者逐项核对了文件清单、签名、迁移的八列、两个期望值的 CSV 和测试的计数，认为并发用例“超时加系统视图里的锁等待”两重证据互相独立、排除了假通过。轻微 4 条，其中 3 条已处理：行锁（Task 3）和幂等键（这个任务）两个并发用例等锁等待会话的上限是 3 秒，很慢的运行器上可能误报失败，放到 10 秒；指纹实现的注释补上“三项用换行分隔没有歧义”“重复的键后写的覆盖先写的”。另一条是实现者报告里一处措辞，不涉及代码
- **和计划不一致的地方及原因**：
  1. `RequestFingerprint` 拆成端口和实现。计划把它写成 `bookkeeping/domain` 里的一个具体类，它要把正文解析成树再序列化，离不开 Jackson；而架构规则禁止领域层和应用层依赖 Jackson。现在领域层是接口，实现在基础设施层的 `JacksonRequestFingerprint`（用自动装配的 `ObjectMapper`）。计划和设计 1.7 节已跟着改
  2. `RequestFingerprintTest` 跟着实现走，放到了测试树的 `bookkeeping/infrastructure/persistence/` 下，仍是不连库的单元测试（TXN-U14）
- **查清并固定成用例的实际行为**（后面的任务要用）：
  - `jsonb` 读回来的文本被 PostgreSQL 重排过：键先按字节长度、再按字节序，冒号和逗号后面补了空格；数值的写法保留（`12.50` 读回来还是 `12.50`），中文不转义。所以重复请求返回的“第一次的响应”语义相同，但不是逐字节一样
  - 指纹对数值的写法：`12.50` 和 `12.5` 相同，`1e2` 和 `100` 不同（没有做特别的规范化；金额是字符串，接口上触发不到）
  - pgjdbc 42.7.15 不能直接绑定 `Instant`，适配器转成 UTC 的 `OffsetDateTime`
  - 适配器不在方法里开事务：有外层事务时加入它；没有时每条语句按自动提交立即生效
- **遗留的问题**：键的行要和应用服务的事务在一起才可靠。应用服务漏了事务时，占键的行会立刻提交、业务却可能回滚，之后同一个键的请求读到“指纹相同、结果为空”。Task 6 必须把占键、业务、存响应放在同一个 `@Transactional` 里，读到缺状态码或正文的结果时按程序错误处理。完整的清除用例（TXN-D09）归 Task 8

### Task 5

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；复核之后的三处小改由控制者直接做
- **时间**：2026-12-27 13:05 到 13:53（实现到 13:30，评审到 13:37，修复到 13:46，复核到 13:48，打磨到 13:52）
- **提交**：`2e13bbb`（实现）；评审后的修复 `c495dba`；打磨 `cec6da4`
- **测试的命令和结果**：`./gradlew test --tests '*Account*'` 通过（三个新测试类 19、8、51 个）；`./gradlew exportOpenApi` 之后 `openapi.json` 只多出 6 个接口和 5 个类型；`./gradlew spotlessApply check` 通过。实现之后、修复之后、打磨之后控制者各用 `./gradlew cleanTest check` 重跑了一遍：683 个、688 个、689 个，都是 0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：修复后通过。第一轮的结论是需要修：评审者确认了控制者核对出来的三处（下面第 2 到 4 条），另外指出 ACT-I06 少一项断言、`icon` 没有长度校验、既有接口的 `operationId` 被顺延改名。修完之后复核，七条都已解决，没有新的重要问题。复核留下的三处轻微由控制者直接改：金额的舍入模式写明；Javadoc 段落的位置；补一条不依赖并发时序的仓储级用例（去掉 `save` 里的 flush 时这条用例会失败，控制者试过）
- **和计划不一致的地方及原因**：
  1. 权限判定不走 `requireAccess(…, LedgerPermission.X)`。计划和控制者的任务说明都让 `bookkeeping` 的应用服务直接引用权限的枚举，但枚举在 `ledger.domain`，架构规则禁止别的模块引用它。实现者照 `requireRead` 的先例给 `LedgerAccessService` 加了 `requireManageAccount`（纯新增）。计划和设计 2.5 节已跟着改，Task 6 照这个先例再加两个方法
  2. “受影响的交易”的方向。计划没有写明方向；用例 ACT-I33 的期望写反了（列的是晚于新期初日期的交易），ACT-I33a 的请求日期是笔误。实现者按写反的 ACT-I33 反方向实现，又把 ACT-I33a 的造数改了来迁就实现。控制者对照需求规格（记到账户的交易日期不能早于期初日期）和 WEB-U15 更正了两条用例：受影响的是早于新期初日期的交易，ACT-I33 是 12-05、12-10 两笔，ACT-I33a 的请求是 12-12。实现改成这个方向。为此给 `TransactionRepository` 加了只读的查询 `findAffectedByOpeningDate(ledgerId, accountId, openingDate, limit)`（计划允许）
  3. 重名的兜底捕获。计划说照 `AuthService` 处理用户名重复的写法，但 `AuthService.register` 自己不加事务、内层服务自己提交，违例在 try 里冒出来；`AccountService.create` 自己带事务，仓储的 `save` 不 flush，违例要到提交时才抛，接不住（并发重名落到 500）。`AccountRepositoryImpl.save` 改成 persist 或 merge 之后立即 flush（Task 1 的类，一处），`update` 的保存也包进捕获。计划已补上
  4. 编辑账户时校验币种是否启用（`ACT_CURRENCY_NOT_ENABLED`）。计划的 `update` 顺序漏了这一步，设计 2.1 节 PUT 的错误码写着“同上”。限定在币种变了且账户没有交易时；有交易的账户改币种由 `ACT_TYPE_OR_CURRENCY_LOCKED` 拦（ACT-I31）
  5. `icon` 加了 `@Size(max = 64)`（表的列宽），用例 ACT-I16 加了一行
  6. `operationId`：springdoc 按方法名生成，账户的 `list`、`detail` 把账本和会话接口的 `operationId` 顺延改名了；用 `@Operation(operationId = …)` 钉成 `listAccounts`、`getAccount`，既有接口的不变
  7. 测试支撑：`TestAccounts` 加了 `createAccount(ledgerId, userId, name, type, terms, openingBalance, openingDate)` 和 `createArchivedAccount(…)`；`AccountServiceTest` 用 Mockito（计划写明）；切片测试的独立环境 MockMvc 自带校验器（实现者反查了 spring-webmvc 确认）
  8. 顺带更正计划 Task 9 的“13 个接口”：那是旧数，应为 23（F-001 的 10 个加这个 feature 的 13 个）
- **遗留的问题**：`list` 里每个账户查一次 `existsByAccount`（N+1），账户的数量少，留到整条分支评审再定要不要合并成一次查询。并发重名的集成用例两个线程不一定真的重叠（结论不受影响，flush 本身由仓储级的用例守住）

### Task 6

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 13:58 到 14:38（实现到 14:17，评审到 14:30，修复到 14:33，复核到 14:37）
- **提交**：`14cc641`（幂等键存响应时由适配器序列化，对计划的调整二）、`b5a5586`（实现）；评审后的修复 `175f849`
- **测试的命令和结果**：`./gradlew test --tests '*Transaction*'` 通过（三个新测试类 21、8、55 个）；`./gradlew exportOpenApi` 之后 `openapi.json` 只多出 5 个接口和 3 个类型，既有接口的 `operationId` 没有变；`./gradlew spotlessApply check` 通过。实现之后、修复之后控制者各用 `./gradlew cleanTest check` 重跑了一遍：772 个、773 个，都是 0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：修复后通过。第一轮的结论是需要修，两处重要：幂等键的“严格 UUID”判断用的是 `UUID.fromString`，而这个 JDK 上它接受 `"1-1-1-1-1"` 这类段长不足的写法（实现者报告里“只接受标准写法”的查证是错的，评审者和控制者各自实测推翻）；原始的请求正文没有留下来时，指纹静默退化成常量。另有七处轻微（201 的媒体类型、一条并发用例的线程池是摆设、重复请求的 `Content-Type` 没有断言、一个用例标题比断言大、TXN-I40 只在 GET 上断了正文、一个没人调用的辅助方法、响应组装里两处防御的口径不一致）。修完之后复核，九条都已解决，没有新的问题
- **和计划不一致的地方及原因**：
  1. 指纹的三个输入怎么进到应用服务。设计定的指纹是方法、路径和请求正文，端口要的是正文文本；应用层不能依赖 Jackson，接口层不能碰领域层。接口层用 `RequestBodyAdvice`（`RawBodyCachingAdvice`，只对标了 `@RecordRawBody` 的参数生效）把原始正文留在请求属性里，Controller 把方法、拼上账本标识的路径、原始正文三个参数传进 `TransactionService.record`；返回值是应用层的 `RecordTransactionResult`（新建的交易，或存下的状态码和正文）。计划已改
  2. `IdempotencyGateway.storeResponse` 的最后一个参数从 `String` 改成 `Object`，由适配器用自动装配的 `ObjectMapper` 序列化。计划和 Task 4 的产出已改
  3. 编辑流水的顺序。计划写的是先 `checkForChange` 再 `change`，但领域服务的第一个参数要是改动后的交易（和改动前的副本比引用有没有变），按计划字面做会是同一实例自己和自己比。实现是先记下改动前的引用（只读副本）、`change`、再 `checkForChange`；检查不过时事务回滚，不会写库。类型不能改的判断放在条件必填之前（TXN-I46 第五行）。计划已改
  4. 权限：照 Task 5 的先例给 `LedgerAccessService` 加了 `requireRecordTransaction`、`requireModifyTransaction`
  5. 每个接口的 `operationId` 显式声明（`listTransactions` 等），不让 springdoc 顺延改名别的接口
  6. 预置分类的名称以种子数据为准：收入的分类是“工资收入”，用例文案里写的 `c工资` 是简称，测试按种子里的名字断言
  7. `TestAccounts` 加了 `recordExpense`、`recordIncome`、`transfer`（直接用聚合加仓储、过一遍领域服务）
- **遗留的问题**：集成测试在共享的测试库里留下幂等键的行，现在靠 `@AfterEach` 里按用户名前缀清理；根因是 Task 4 的 `IdempotencyAdapterIntegrationTest.deleteOlderThanDeletesOnlyOlderRows` 断言全局的删除行数，Task 8 改 `deleteOlderThan` 签名时把它改成只断言自己的行。接口文档里响应的媒体类型都是 `*/*`（只有记一笔的 201 这次钉成了 `application/json`），留到整条分支评审定要不要统一。TXN-I29 里收集结果的 `CopyOnWriteArrayList` 可以换成普通的 `ArrayList`（纯痕迹）

### Task 7

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 14:41 到 15:22（实现到 14:47，评审到 15:10，修复到 15:16，复核到 15:22）
- **提交**：`8fe873e`（实现）；评审后的修复 `31d7307`
- **测试的命令和结果**：`./gradlew test --tests '*CategoryEndpointsIntegrationTest*' --tests '*TransactionDefaultsIntegrationTest*'` 先因为类不存在编译失败，实现后 11 个全过；`./gradlew exportOpenApi` 之后 `openapi.json` 只多出 2 个接口和 5 个类型，既有接口的 `operationId` 没有变；`./gradlew spotlessApply check` 通过。实现之后、修复之后控制者各用 `./gradlew cleanTest check` 重跑了一遍：784 个、785 个，都是 0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：修复后通过。第一轮的结论是需要修，只有一条重要：默认值的退路要排除信用卡，这条规则只有实现、没有测试（删掉过滤器整套测试照样全绿），而账本先建信用卡再建现金账户时这个分支是可达的。控制者在用例文档里加了 TXN-I55a，实现者补了集成测试，并用“临时撤掉过滤器、看到只有这条用例失败”证明了它钉住了这条规则。其余三条轻微都留到以后（见遗留的问题）
- **和计划不一致的地方及原因**：
  1. 多一个文件 `CategoryListResponse`：设计 2.2 节的响应形状是 `{ items: [...] }`，契约测试要求响应类型的每个属性都在 required 里，要有包装的类型；服务的签名照计划不变，包装在 Controller 里做
  2. `TransactionDefaultsResponse` 里用两个嵌套的 record（`CategoryDefaults`、`TransferDefaults`），接口文档里生成的是独立的类型
  3. `CategoryRepositoryImpl` 把排序抽成共用的私有方法，原来的 `findAllByLedgerId` 行为不变
  4. 动了两个既有测试文件各一处（`TransactionControllerValidationTest` 构造 Controller 的参数、`CategorySetupServiceTest` 的替身补新方法），都是实现强加的
  5. 新增用例 TXN-I55a（见上）；计划的测试清单和用例的索引跟着加
- **遗留的问题**：两个 GET 的 200 在接口文档里媒体类型是 `*/*`，和既有的 GET 一致，留到整条分支评审统一处理；“上次使用的分类被隐藏后退成空”这条分支在 F-002 里触发不到，F-003 做隐藏功能时补用例；几个集成测试类各自复制了一套请求和断言的辅助方法（照 F-001 的写法），到抽测试公共件的时候合并

### Task 8

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审后的两处小改由控制者直接做
- **时间**：2026-12-27 15:00 到 15:18（实现到 15:10，评审到 15:15，打磨到 15:17）
- **提交**：`e8bdf94`（实现）；评审后的打磨 `55011d6`
- **测试的命令和结果**：`./gradlew test --tests '*TransactionMaintenanceJobsTest*' --tests '*IdempotencyAdapterIntegrationTest*'` 通过（4 个和 6 个）；`./gradlew spotlessApply check` 通过。实现之后、打磨之后控制者各用 `./gradlew cleanTest check` 重跑了一遍：都是 789 个，0 失败、0 跳过，覆盖率的底线检查通过
- **评审结果**：通过，一轮。评审者核实了两条删除语句的边界都是严格小于、条件落在删除时间或创建时间上、没删除的行不会被选中；按批删时子查询按标识排序、每批在仓储或适配器里各开一个事务、循环的终止条件正确；任务类只编排；端口和适配器的注释和实际行为一致。轻微 3 条：幂等键正好 24 小时的边界没有专门的行（键走的是 `JdbcTemplate` 的路径，和交易的 Hibernate 原生查询不是一条路）、`deleteOlderThan` 的注释把调用方的循环和方法自己的契约写在一起了、报告里引用的日志样式（不涉及代码）。前两条已在打磨里处理
- **和计划不一致的地方及原因**：
  1. 控制者加了三条用例：没删除的交易不动；1001 笔交易和 1001 行键验证循环到删完（只删一批的实现会剩 1 行）；cron 和时区的断言。计划只写了 TXN-D09。计划已补上
  2. 交易的按批删除用原生的 `@Modifying` 查询：JPQL 的批量删除没有 `limit`。控制者的任务说明里写“原生查询绑不了 `Instant`、要转成 `OffsetDateTime`”，实现者用探针实测这个版本的原生查询可以直接绑定，没有照说明绕路；适配器里走 `JdbcTemplate` 的那条仍要转换。计划已补上
  3. `JdbcIdempotencyAdapter.deleteOlderThan` 按批各开一个事务（`TransactionTemplate`），适配器类的注释改成“占键、读结果、存结果不开事务，清除按批各开一个事务”
  4. `IdempotencyAdapterIntegrationTest.deleteOlderThanDeletesOnlyOlderRows` 除了跟着签名改，还改成只断言自己的行：Task 6 发现共享的测试库里别的用例留下的键行会污染它对全局删除行数的断言。计划已补上
  5. 实现者用临时的探针类查证了两件事（`@Modifying` 的查询没有事务时抛 `InvalidDataAccessApiUsageException`；原生查询可以直接绑定 `Instant`），跑完即删，样本和输出在任务报告里；“没有事务时抛异常”这条由四条用例隐式钉住（测试基类不带事务，去掉事务模板它们都会失败），没有另写常驻的用例
- **遗留的问题**：没有

### Task 9

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；复审后的一条冗余断言由控制者直接删掉
- **时间**：2026-12-27 15:22 到 15:57（实现到 15:32，首轮评审到 15:43，修复轮到 15:50，复审到 15:56，打磨到 15:57）
- **提交**：`ee974ac`（五个实体取时间的写法）、`a756f84`（去掉多余的查询）；修复轮 `50d50e5`、`11a677f`、`24681f4`；复审后控制者的打磨 `9ff7bdc`
- **测试的命令和结果**：实现之后、修复轮之后、打磨之后控制者各用 `./gradlew cleanTest check jacocoTestReport` 重跑了一遍：依次是 802 个、806 个、806 个，都是 0 失败、0 跳过，覆盖率的底线检查通过。领域层有未覆盖分支的类只有三个：`Ledger` 93.8%、`Transaction` 92.9%、`Account` 96.7%，其余有分支的类都是 100%。`exportOpenApi` 之后 `openapi.json` 没有差异
- **评审结果**：需要修，一轮修复后复审通过。评审者核实了五个实体都没有时钟字段、没有漏掉会改状态却不更新修改时间的方法，`canAccess` 改用取到的账本定角色之后判定的语义和原来逐字等价（三种情况逐一对照），别人访问和访问不存在的账本还是同一个 403，两条查询次数的用例先失败后通过、确实数到了注入进去的那个仓储。重要 1 条：`canAccess` 和新加的 `accessibleLedger` 里权限判定逐字重复——这是账本模块唯一的安全判定，F-004 加家庭成员的角色时两份要同步改，收成私有的 `allows`。轻微 5 条：`User.recordLoginFailure` 没有像另外三个修改方法那样校验当前时间非空（传空会把修改时间静默写成空，拖到写库才被拦下）；集成测试里一个没人调用的辅助方法；`MicrosecondClock` 和四个仓储实现的类注释还在说“时钟字段”（后四处是控制者看到的）；一条重复的断言（无害，不动）；`roleOf` 改完后没有调用方。复审确认全部解决，另指出一条不增加信息的断言，控制者删掉了
- **和计划不一致的地方及原因**：
  1. `ApiEndpointsIntegrationTest` 没有改：它测的是横切的行为（401、请求标识、校验），不是接口的总清单。清单核对落在 `OpenApiContractTest` 的 23 个接口上，都是全过的
  2. 集成用例“拨到某个时刻后改一个分类、一个账本，断言 `updated_at`”落不到：账本和分类在这个 feature 里没有修改方法。改成拨到 T1 建账号，断言用户、账本、启用的币种、预置分类四张表的创建时间都是 T1（同样证明它们不再绕过注入的时钟），再拨到 T2 改一次当前选择，断言那一行的两个时间都是 T2。计划已改
  3. “判一次权限只查一次账本”的单元测试用替身的调用计数，没有用 Mockito：`LedgerAccessServiceTest` 本来就是手写的仓储替身。计划已改
  4. `LedgerSelectionService` 原来没有注入时钟（控制者的任务说明写错了），给它加了 `Clock`；账本详情修复前是 3 次查询而不是计划估的 2 次（`canAccess` 自己就查了两次），修复后 1 次
  5. `roleOf` 删掉：`canAccess` 改完后它在主代码里没有调用方，应用层是模块对外唯一的面，不留公开的死方法；F-001 的计划把它列为产出，那份计划作为历史记录不动，F-004 需要的角色查询到时按真实的形状加。计划已改
  6. `LedgerServiceTest` 不存在也没有新建：`getLedgerFor` 只是两个委托调用，由集成测试的查询次数用例覆盖。计划已改
  7. 四个仓储实现的类注释原来写“merge 会丢掉聚合里瞬态的时钟字段”，时钟字段删掉后这个理由不成立了，但区分 persist 和 merge 仍然必要：主键由应用赋值，Spring Data 自己的 `save` 只凭标识是否为空判断新实体，会把没保存过的聚合也拿去 merge。实现者反汇编了 spring-data-jpa 4.1.4 的 `SimpleJpaRepository.save`、`JpaMetamodelEntityInformation.isNew` 和 spring-data-commons 的 `AbstractEntityInformation.isNew` 核实后才写
- **遗留的问题**：
  - F-001 遗留问题表的第 5 条（三个实体自建时钟）和第 6 条（账本的详情多查一次库）由这个任务处理掉了，F-001 的[测试与验收](../../F-001-sign-in-and-ledger/testing/README.md)里那两行还没有标成已处理，留到 Task 16 文档同步时一起改
  - `CLAUDE.md` 里“写业务模块时照着 `sample`”那一条和测试树里的样例模块还是“聚合里存时钟、`@PostLoad` 里补回来”的旧写法，和现在的约定不一致；样例模块在测试树里，这个任务没动，留到 Task 16（改 `CLAUDE.md` 之前先给产品的负责人看）
  - 账本和分类将来加修改方法时（F-003、F-005）要带 `now` 更新修改时间：取时间的 `@PreUpdate` 已经没有了，这一点由约定和评审守着
  - `LedgerEndpointsIntegrationTest` 用 `@MockitoSpyBean` 之后单独起一个 Spring 上下文，整套测试多几秒的启动时间，接受

### Task 10

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成
- **时间**：2026-12-27 15:59 到 16:14（实现到 16:03，评审到 16:09，修复轮到 16:11，复审到 16:14）
- **提交**：`c31cd56`（声明图标包为直接的依赖）、`a167ba3`（抽出公共边距并替换五处）、`6cd6cdf`（三个公共件和重新生成的类型）；修复轮 `6b2de23`、`246b388`
- **测试的命令和结果**：实现之后、修复轮之后控制者各在 `apps/web` 重跑了一遍 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm gen:api:check` 和 `pnpm audit --audit-level high --registry=https://registry.npmjs.org`：依次是 27 个文件 110 条、113 条，全部通过，退出码都是 0（审计有 1 条中危，低于门槛；锁文件只多了图标包的直接引用）。“今天”的函数在 `TZ=UTC`、`TZ=Asia/Shanghai`、`TZ=America/New_York` 三个时区下各跑了一遍全量，都通过
- **评审结果**：需要修，一轮修复后复审通过。评审者核实了四舍五入是真正的十进制舍入（`2.675` 给 `2.68`，浮点数的 `toFixed` 会给 2.67）、千分位只加在整数部分、负号不经 `Intl`；“今天”的函数钉死了语言环境和时区、按部件的类型取值，评审者在两个时区的环境里各复现了一遍；五个默认键和设计 3.3 节逐字一致，映射表是穷尽的；每个图标的渲染断言有牙；重新生成的类型文件只有新增（386 行，没有删改）。重要 1 条：`formatAmount` 对 `"NaN"`、`"Infinity"` 这类字符串给出 `"NaN.undefined"`（控制者用探针试出来的：decimal.js 不把它们当错误，接不住），补上“不是有限数就给占位符”和三条用例。轻微 2 条：“今天”的函数取不到年月日的部件时静默返回空串，改成抛程序错误；图标集所在的文件没有标明只能从客户端的模块树里引入（图标包在模块顶层用了 `createContext`、包里没有 `"use client"`，被服务端组件直接引入会在构建时出错），在文件头写明。复审确认全部解决
- **和计划不一致的地方及原因**：
  1. 设计 4.3 节写“保留两位，加币种的符号”，实现不加：计划的签名没有币种的参数，用例和需求规格里显示的金额都没有符号，币种的符号随多币种（F-005）才有。设计已改
  2. 负号用 ASCII 的 `-`：用例 WEB-U04 的表就是这么写的（WEB-U02 的文字里是排版用的 `−`，显示和断言都用 ASCII 的）
  3. `AccountTypeValue` 从生成的类型里取（`AccountResponse["type"]`）：接口契约里账户类型的枚举是内联的、没有单独命名，生成的文件里没有 `AccountType`。计划已补
  4. 预置图标集一共 15 个键（五个默认键，每种类型再加两个备选），备选的名字和图标由实现者按设计 4.3 节的授权定的，对照表写在文件的注释里
  5. 公共边距的值写成 `1rem`（照 `PublicLayout.module.css` 的写法，默认根字号下等于原来的 16px）
  6. 任务说明里“在三个时区下各跑一遍 `ledger-date` 的测试”用的命令过滤词不生效（`pnpm test -- ledger-date` 跑的是全量），实际是三个时区下各跑了全量，比只跑一个文件更严；以后跑单个文件用 `pnpm exec vitest run <路径>`
  7. 修复轮的提交 `6b2de23` 的标题是控制者给定的，以名词开头，不合“动词开头”的约定；分支最后用 squash 合并，不单独改写
- **遗留的问题**：F-001 遗留问题表的第 7 条（`Alert` 的内联边距）由这个任务处理掉了（那张表写的是六处，开工前核对时仓库里剩五处，五处都换了），表里那一行留到 Task 16 一起标成已处理

### Task 11

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审后的一处小改由控制者直接做
- **时间**：2026-12-27 16:15 到 16:33（实现到 16:23，评审到 16:29，打磨到 16:33）
- **提交**：`c43ac4d`（首页的账户合计、列表和记账入口）；评审后控制者的打磨 `41c8a73`
- **打磨**：`features/ledger/server-api.ts` 开头加 `import "server-only"`（照 F-001 的 `auth.ts`），客户端模块引入它在构建期就报错，不只靠注释守
- **测试的命令和结果**：实现之后、打磨之后控制者各在 `apps/web` 重跑了 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`：都是 31 个文件 125 条，全部通过，退出码都是 0（生产构建里首页是按请求渲染的动态路由）
- **评审结果**：通过，一轮。评审者核对了取数的顺序和地址（两次请求逐字断言，多带一个参数就会失败）、三种状态（空账户、有账户、四个入口照旧）、文案和 WEB-U02 逐字一致、`Listy` 用到的四个属性在 antd 6.7.5 里都存在、WEB-U02 的每一项期望都落到断言上、类型导入不会留下对图标集的运行时依赖。轻微 4 条：记账入口是链接里包着一个按钮（HTML 规范不建议交互元素嵌套；导航行为正常，antd 的 `Button` 只能靠 `href` 渲染成原生链接，没有既合法又保留客户端导航的写法，留到整条分支评审时统一决定）；测试里造账户的工厂在三个文件里各有一份（到第四份时抽成公共的）；“金额为负”的判断在三处各写了一遍（后面再用到时抽成一个函数）；服务端专用的模块只靠注释守（控制者已加 `import "server-only"`）
- **和计划不一致的地方及原因**：
  1. `features/accounts/api.ts` 没有建：这个任务没有客户端取数，到 Task 12（添加、编辑账户）才有，不为对上文件清单建空文件。计划已改
  2. 账本的标识不是计划写的从 `CurrentLedger` 上下文取：首页是服务端组件，读不到客户端的上下文，`UserResponse` 里也没有这个标识，`GET /users/me/current-ledger` 不存在。新建 `features/ledger/server-api.ts` 的 `currentLedgerId()`（取 `/ledgers` 找当前的账本，找不到抛程序错误、不回退到第一项），首页和后面的账户管理、流水页共用。计划已改
  3. 新建了计划没点名的 `features/accounts/account-type-names.ts`（类型的中文名，Task 12 的表单共用）和三个测试文件（`AccountTotals.test.tsx` 是拆断言要建的；页面级的测试和 `currentLedgerId` 的测试是控制者要求的）
  4. 空账户时四个入口照旧显示（设计 4.2 节只写了“这时不显示合计”）
  5. 列表用了 antd 6.7.5 的 `Listy`（`List` 在这个版本已经废弃，测试里会打告警），这个代码库里是第一次用
- **遗留的问题**：
  - 记账入口“链接里包着按钮”的写法，整条分支评审时连同可达性一起统一决定
  - 首页的两项合计是账本里全部账户（含已归档）的合计，列表只列正常的账户（需求 2.3 第 16 条和接口定的口径），页面上没有说明
  - vitest 启动时有一条 Vite 配置加载方式的提示（`vitest.config.ts` 被当成 CommonJS 加载），F-001 时就有，留到 F-006 顺手处理

### Task 12

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审后的四处小改由控制者直接做
- **时间**：2026-12-27 16:33 到 17:03（实现到 16:51，评审到 16:58，打磨到 17:03）
- **提交**：`ae47d09`（抽出共用的行组件和造数工厂）、`7444c5e`（三个页面、表单、管理列表）、`a787ffe`（合并表单里重复的条款组装）、`e7d978b`（格式归一）；评审后控制者的打磨 `84f87d2`
- **测试的命令和结果**：实现之后、打磨之后控制者各在 `apps/web` 重跑了 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`：都是 36 个文件 140 条，全部通过，退出码都是 0（三个新路由在生产构建里都是按请求渲染的动态路由）
- **评审结果**：通过，一轮。评审者核实了两个点名的错误码落在用例要的位置、再次提交时上一次的错误会先清掉再按结果重设；比例单位的换算对着接口的校验（0 到 1 的比例）核实是对的；锁定规则和请求正文的形状（对照 `openapi.json`）没有多发或漏掉字段；隐藏起来的条款字段不参与校验、也不进正文；WEB-U13 到 WEB-U17 的每一项期望都落到断言上；两处“按真实行为修正断言”是对齐组件库和断言库的真实语义，不是放宽。轻微 9 条，控制者改了 4 条：WEB-U14 补上“图标可以改”的断言；受影响交易的列表从内联样式改成 CSS 模块里的类；账户都归档了时空状态的文案和从来没有过账户分开；期初余额格式错误的提示不再把“可以为负”写死（信用卡那一项是期初欠款）。其余 5 条不动，记在下面
- **和计划不一致的地方及原因**：
  1. 提交是四次不是一到两次：格式归一和自审发现的去重各单独一次（一次提交只做一件事，格式化和逻辑修改分开），没有改写已有的提交
  2. 最低还款额比例在表单里按百分比输入、提交时除以 100：接口的比例是 0 到 1（`CreditTerms` 的校验），需求写的是“默认 10%，大于 0 且不大于 100%”。计划已补
  3. 两个错误码由表单自己安排位置，和 F-001 的通用写法相反：`ACT_OPENING_DATE_AFTER_TRANSACTIONS` 的明细在表单上方（通用写法会落到期初日期的输入框下面），`ACT_NAME_DUPLICATE` 在名称下面（接口没有给字段明细，通用写法会放在表单上方），都是用例要的位置。计划已补
  4. 账单日、还款日用文本框加整数校验（`InputNumber` 的范围在输入的瞬间不参与表单的校验），排序用 `InputNumber`
  5. 账户管理页在没有状态正常的账户时显示空状态（计划没写）
  6. 新建了计划没点名的 `AccountListItem`（从 Task 11 的列表里抽出的行组件，首页和账户管理共用）和 `test-fixtures.ts`（三个测试文件里逐字重复的造数工厂）。计划已补
- **遗留的问题**：
  - 接口允许的最低还款额比例到小数点后六位，表单按百分比只留两位小数回填，比例更长的账户每次保存要先手动四舍五入（现在只有这个表单能写比例，触发不到）
  - 期初日期的客户端校验只查格式和“不晚于今天”，不查日历上有没有这一天（`2026-02-30` 会交给接口拦）
  - 账单日、还款日的两个校验器，以及两个列表组件里“动作失败”的状态，各有一份近似重复，出现第三个使用方时收拢

### Task 13

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审指出的问题由原来的实现者修复，同一个评审者复审
- **时间**：2026-12-27 17:03 到 17:36（实现到 17:20，修复到 17:31，复审和真实运行的检查到 17:36）
- **提交**：`92970ad`（流水列表、详情、编辑和删除，外壳的导航加上“流水”“账户”）；评审后的修复 `a052eb7`
- **测试的命令和结果**：实现之后、修复之后控制者各在 `apps/web` 重跑了 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`：实现之后 40 个文件 156 条，修复之后 40 个文件 157 条，全部通过，退出码都是 0
- **在真实运行的应用里检查**：修复之后控制者把前端构建后启动，用接口注册账号、建一个账户、记一笔支出，带着会话的 Cookie 打开首页、账户管理、添加账户、编辑账户、流水（不带和带账户筛选）、流水详情、越界页码的流水共 8 个地址：都是 200，页面上的文字和预期一致（流水页“共 1 笔”和这一行的日期、类型、分类、账户、备注、-30.00；越界的页码显示“这一页没有流水”和“上一页”），页面的源码里没有错误的摘要。查完停掉前端服务
- **评审结果**：一轮“需要修”之后复审通过。首轮一处严重：`TransactionList` 没有标成客户端组件，却把函数属性 `itemRender` 传给 antd 的 `Listy`（入口是客户端组件），真实的流水页一打开就会抛错。单元测试和生产构建都照不到服务端和客户端组件之间的边界（vitest 里没有这条边界，`next build` 不预渲染动态路由），是评审者对着仓库里另外三处用 `itemRender` 的组件看出来的。轻微 2 条，都在修复轮改掉：越界的页码（比如 `?page=999`）被当成空账本，显示“还没有流水”并藏掉分页；两个下拉组件的实现逐字相同。复审核实了标成客户端组件之后传进去的属性都能序列化、两种“空”的分支互斥、原有的用例各归各的分支、新用例先失败再通过、提交的标题和正文合规，没有新的严重或重要问题
- **和计划不一致的地方及原因**：
  1. `TransactionList` 是客户端组件（计划没写）：它渲染 antd 6.7.5 的 `Listy`，`itemRender` 是函数属性，过不了服务端到客户端的边界。计划已补
  2. 分页由 `TransactionList` 在内部渲染（计划写的是页面把响应交给 `TransactionList` 和 `TransactionPagination` 两个组件）：WEB-U11 的翻页用例归在列表的测试里，带账户筛选时翻页要保留 `accountId`，放在列表里最顺。计划已补
  3. 新建了计划没点名的 `TransactionFields.tsx`（两个下拉、选项的组装、金额和日期的校验规则，Task 14 的记一笔表单复用）、`TransactionAmount.tsx`（金额的显示，列表和详情共用）、`transaction-type-names.ts`（类型的中文名）、流水这边的 `test-fixtures.ts`、`src/lib/amount-rules.ts`（金额的校验规则从 `AccountForm` 里抽出来，账户表单和流水表单共用）和两个页面的测试。计划已补
  4. 两种“空”分开：账本里一笔都没有显示“还没有流水”和记一笔的入口；有流水但这一页没有（比如越界的页码）显示“这一页没有流水”，分页照常。计划已补
  5. 登录保护的测试断言的是页面先调了 `requireUser()`（计划写的是断言重定向的结果）：重定向的目标由 F-001 的 `auth.test.ts` 锁着，这里不重复
  6. 编辑时备注空着就不放进正文：接口对缺了的 `note` 是清空（`Transaction.change` 里 `this.note = note`）
  7. 支出和转账的金额用默认色显示负数，不用红色（WEB-U10 只要求收入带样式；红色留给余额为负这类警示）；分类的下级缩进两个全角空格跟在父级后面；“今天”在校验时现取，表单开着跨天也按新的算
- **测试用例的更正**：WEB-U10 的前置条件原来写“另一笔收入带本金金额”，和预期结果的“三行、共 3 笔”对不上；实现和测试按预期结果做（带本金金额的是三笔里的那笔收入），用例的前置条件已改成一致
- **遗留的问题**：
  - 按账户筛选流水时，转账的金额一律按转出的视角显示负数：筛选的账户是转入方时，那一行对这个账户是钱进来、却显示负数。这是设计 4.2 定的口径，F-003 做流水的查找和显示时再定
  - 分类被隐藏后，它的下级不出现在编辑表的选项里（父级不在列表里就不列）；分类管理在 F-003，到时一并看
  - 越界的页码显示“第 999 页，共 1 页”和“上一页”，能点回来，但没有自动跳到最后一页

### Task 14

- **执行人**：实现由一个子代理完成，评审由另一个子代理完成；评审后的两处小改由控制者直接做
- **时间**：2026-12-27 17:50 到 18:10（实现到 17:57，评审到 18:05，打磨到 18:10）
- **提交**：`39665ac`（`apiClient.post` 加可选的请求头参数）、`c54846a`（记一笔和转账的页面与表单）；评审后控制者的打磨 `87b02ab`
- **测试的命令和结果**：实现之后、打磨之后控制者各在 `apps/web` 重跑了 `pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`：实现之后 44 个文件 189 条，打磨之后 44 个文件 190 条，全部通过，退出码都是 0
- **在真实运行的应用里检查**：实现之后控制者把前端构建后启动，用接口注册账号、建两个账户、记一笔支出，带着会话的 Cookie 打开记一笔页（不带参数、`type=income`、带 `next` 和 `accountId` 三种）和转账页：都是 200，类型、账户和分类的默认值和需求一致（支出的账户和分类是上次用的；收入没有上次的记录，分类不预选；`accountId` 指定的账户预选；转账的转出账户是默认的现金账户），页面的源码里没有错误的摘要。又经前端的代理带 `Idempotency-Key` 提交：同键同文两次都是 201 且标识相同，同键不同文 409 `IDEMPOTENCY_KEY_REUSED`，不带键 422。查完停掉前端服务
- **评审结果**：通过，一轮。评审者逐项核对了交给表单的属性都能序列化、金额的五条规则对 WEB-U06 的四种输入恰好各报一条、幂等键挂载时生成一次且失败后不变、请求头确实发出、默认值的映射和切换类型时的行为、提交的正文和契约一致（没有多发的字段）、成功和失败的处理、两个页面的取数顺序和地址、WEB-U05 到 WEB-U09a 的每一项期望都有断言、`next` 经过站内路径的校验、提交的标题和正文合规（引用的“决策 06”对得上）。轻微 7 条，控制者改了 2 条：账户表单的额度加 `validateFirst`（见下面第 2 条）；给共用的金额规则补上空、`.5`、`1e3`、整数 16 位四种写法的断言。其余 5 条不动，记在下面
- **和计划不一致的地方及原因**：
  1. 转账页只取账户和默认值两个接口（计划写的是两个页面都取三个）：转账没有分类字段，取了分类没有调用方。计划已补
  2. 金额的校验改成五条有顺序的规则（WEB-U06 要三种不同的提示，一条格式规则做不到）：空、不是数字、整数位超过 15 位、小数位多于两位、不大于 0，每条输入只报命中的第一条（`validateFirst`；antd 6.7.5 默认把没通过的规则全显示出来）。编辑表共用这一份规则，提示的文案跟着变了（它的用例没有规定文案）；“整数位超过 15 位”的文案是控制者定的。为此“大于 0”的校验改成对负数也比较，账户表单的额度随之加了 `validateFirst`，行为不变。计划已补
  3. 查询参数是数组时按没传处理（流水列表页对 `page`、`accountId` 是取第一个）：两个页面的写法不一致，是控制者在任务说明里前后写得矛盾，实现者按测试的要求做的；整条分支评审时统一
  4. 提交是两次（计划写一次）：`apiClient` 加请求头的参数单独一次
  5. 类型的切换用 `Radio.Group` 的按钮样式（`Segmented` 渲染出来的单选按钮没有可访问的名称，端到端的用例点不到）
  6. WEB-U06 的“清空分类”用“切到收入”实现：分类的下拉没有清空的按钮，切到收入后分类空着，校验走的路径相同
  7. 新建了计划没点名的两个页面的测试
- **遗留的问题**：
  - 四个表单（账户、编辑流水、记一笔、转账）各有一份近似的提交骨架（提交中的状态、表单上方的说明、落错、金额和日期的输入），约 25 行逐字重复：整条分支评审时收拢（评审者建议作为既定的跟进项）
  - 提交期间在输入框里按回车仍会再提交一次：幂等键相同、正文相同，服务端不会记两笔，但跳转和刷新可能各跑两次；四个表单共有的既有行为，收拢骨架时一起处理
  - 页面测试里“只把正常的现金账户交给表单”是行为级的断言（表单也过滤一层，单删页面的过滤测试不会红）；“请求没有成功”的分支没有测试；记一笔页没有 `next` 为数组的用例
  - 记完账回到首页之外的页面（比如流水列表）时没有“余额为负”的提示：需求第 31 条的提示落在首页（WEB-U02），表单自己不提示
  - 第一次提交其实到了服务端、但响应丢了的时候，用户改了内容再提交会得到 409：表单显示接口的说明，幂等键按设计不变，要离开表单再进来才能换一个键，没有“换一个键”的入口
