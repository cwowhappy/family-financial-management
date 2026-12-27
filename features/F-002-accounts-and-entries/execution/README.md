# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 0 个，共 17 个 |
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
| 5、6、7、9 ↔ 接口契约 | `OpenApiContractTest` 的清单和 `@DisplayName`、`services/api/openapi.json` | 一致。三个任务分别加 6、5、2 个接口，都在同一个任务里重新导出；Task 9 核对一共 13 个 |
| 9 ↔ 1、2 | 实体取时间的写法 | 一致。新实体一开始就不存时钟；Task 9 把 F-001 的五个实体改成同样的写法，并去掉权限判定和账本详情里多余的两次查询，`LedgerService.getLedger(ledgerId)` 不动（Task 5 用它取启用的币种） |
| 9 → 10 | `services/api/openapi.json` 定稿 | 一致。Task 10 之后才生成前端的类型 |
| 10 → 11、12、13、14 | `formatAmount`、`todayInLedgerZone`、`ACCOUNT_ICONS`、`defaultIconFor`、`types.gen.ts` | 一致 |
| 11 → 12 | `features/accounts/api.ts`、账户列表的组件 | 一致。Task 11 新建，Task 12 扩展 |
| 12 ↔ 13 | `features/app-shell/components/AppShell.tsx` 的导航 | 一致。只在 Task 13 改（两个页面到那时才都有） |
| 13 → 14、15 | `features/transactions/api.ts`、`TransactionForm`（编辑已有的一笔）、`apiClient` 带请求头的参数 | 一致。记一笔的表单在 Task 14 另写，不和编辑共用一个组件 |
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
