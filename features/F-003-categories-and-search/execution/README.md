# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 0 个，共 17 个 |
| 提交的范围 | 分支 `feature/f-003-categories-and-search`，从 `main` 的 `bf66c11` 之后起 |
| PR | 开发中，合并后填 |

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后选定，和 F-001、F-002 相同）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。每个任务的记录写明执行人是实现它的子代理、评审的结果、和计划不一致的地方。

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

这一遍核对在计划评审之前由独立的评审者对着代码做过一次（[计划评审](../plan/评审.md)），开工前又按下面的表复核了一遍。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 12 | `useFormSubmit({ onSubmit, onError })` 返回的 `pending`、`submit` | 一致。Task 12 的新表单直接用它 |
| 2 → 6、7、8 | 集成测试的公共件（请求、解析、断言） | 一致。名字和签名由 Task 2 定下并写进它的报告，后面的任务照报告用；Task 2 还要在现有的 `support/TestRequests` 和新公共件之间二选一（计划评审 P-15） |
| 3 → 4、6、8 | `Category.create`、`change`、`hide`、`unhide`；`CategoryPolicyDomainService` 的十个方法；`CategoryRepository.save`、`findAllForUpdate`、`delete`；`CategoryErrorCode` | 一致。Task 4 用 `findAllForUpdate`，Task 8 只用 `withDescendants` |
| 4 → 6 | `TransactionRepository` 的 `recategorize`、`applyPrincipalAmount`、`clearPrincipalAmount`、`existsByCategory` | 一致 |
| 5 → 7 | `Tag.create`、`rename`；`TagRepository` 的六个方法；`TagErrorCode` | 一致。计划评审 P-10 之后仓储方法的名字照设计 1.3 节 |
| 6 → 11、12、13 | `CategoryService`、`CategoryResponse`（加 `status`、`isPreset`）、`LedgerAccessService.requireManageCategory` | 一致 |
| 7 → 11 | `TagService`、`TagResponse`、`TagListResponse` | 一致 |
| 8 → 14 | `TransactionFilter.of(…)`、`TransactionService.list(userId, ledgerId, filter, page, pageSize)`、`TransactionListResponse`（加 `incomeTotal`、`expenseTotal`） | 一致 |
| 9 → 10 | `services/api/openapi.json` 定稿、`src/lib/api/types.gen.ts` | 一致。Task 10 一开始先跑 `pnpm gen:api` |
| 10 → 11、12、13、14 | `firstParam`、`listParam`、`transferSign`、`buildCategoryTree`、`flattenTree`、`descendantIds`、`indentLabel`、分类图标集 | 一致 |
| 11 → 12 | `features/categories/api.ts`、公共的“动作失败”状态 | 一致。Task 12 往同一个 `api.ts` 加三个方法 |
| 11 ↔ F-002 的账户页 | `AccountManageList`、`ArchivedAccounts` 换成公共的“动作失败”状态 | 一致。行为不变 |
| 6 ↔ F-002 的分类只读列表 | `CategoryQueryService` 并进 `CategoryService`，`CategoryController` 改用它；TXN-I51 到 TXN-I54 沿用 | 一致 |
| 8 ↔ F-002 的流水列表 | 删 `findAllByLedgerId(ledgerId, accountId, page, pageSize)`、`LIST_CONDITIONS`、`selectPage`、`countPage`；`TransactionQueriesTest`、`TransactionServiceTest`、`AccountEndpointsIntegrationTest`、`TransactionEndpointsIntegrationTest` 里的调用一起改 | 一致。后三个类是计划评审 P-01 补上的 |

核对中没有发现签名对不上的地方。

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

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**（通过；或修复了几轮后通过；搁置的发现及理由）：
- **和计划不一致的地方及原因**：
- **遗留的问题**：
