# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 0 个，共 19 个 |
| 提交的范围 | 分支 `feature/f-004-family`，从 `main` 的 `067f89a` 之后起（`f5ad566` 是这个 feature 的第一个提交） |
| PR | 还没有 |

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后选定，和 F-001 到 F-003 相同）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。

这一遍核对在计划评审之前由独立的评审者对着代码做过一次（[计划评审](../plan/评审.md)），开工前又按下面的表复核了一遍。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 2、5、7、8 | `BusinessDates`（时区和“今天”） | 一致。Task 1 把 `LedgerDates` 的时区和“今天”挪到 `shared.domain.BusinessDates`，`LedgerDates` 只留转发；档案的“今天”由应用服务从这里取了传给聚合 |
| 1 → 5、7 | `UserService.listByIds`、`shared.api.ClientRequests.of` 和它返回的 `shared.application.ClientInfo` | 一致 |
| 1 → 8 | 限流的两条路径（`check`、`accept`）共用一个限流器，`join-per-minute` 默认 10 | 一致（计划评审的问题 1 之后） |
| 1、2、4 | 迁移的编号：Task 1 建 `V0015`，Task 2 建 `V0013`，Task 4 建 `V0014` | 见下面的调整第 2 条 |
| 1、2、4 → 11 | `SchemaMatchesDesignMigrationTest` 的清单和两个 CSV、`TransactionsMigrationTest` | 一致，三个任务依次改 |
| 2 → 3 | `FamilyRepository.findActiveMembershipOf`、`existsActiveMembershipOf`（JPQL）；`TestFamilies` 夹具 | 一致 |
| 2 → 5、6、7、8 | `Family`、`MemberProfile`、`Invitation` 的方法，`FamilyRepository`、`MemberProfileRepository` 的方法 | 一致，名字照设计 1.2、1.3 节 |
| 2、3 | `Ledger.createFamily`、`ledgers.family_id` 的外键（`V0013` 里补；这一列 F-001 就有，Task 3 不动表） | 一致 |
| 3 → 5、6、9 | `LedgerService.createFamilyLedger`、`findFamilyLedger`、`listAccessibleLedgers`、`markDeleted`、`getLedger`；`LedgerSelectionService.select`、`remembered` | 一致。`getLedger`、`select` 现在就有 |
| 3 → 12、13、16 | `LedgerResponse.familyId`、`LedgerListResponse.fellBackToPersonal`（`openapi.json`、`types.gen.ts`） | 一致。前端任务各自跑 `pnpm gen:api` |
| 4 → 6、7 | `LedgerDataPurgeService.purge`、`memberProfileInUse` | 一致 |
| 4 → 9 | `Transaction.record`、`transfer`、`change` 的新参数；`TransactionRepository.existsByMemberProfile` | 一致 |
| 5 ↔ 6 | `FamilyService`、`FamilyController`（同一个类，先后改）；`MemberProfileRepository.deleteByFamilyId`；审计的“转让管理员”“解散家庭” | 一致 |
| 5 → 8 | `TestFamilies` 的“加成员、加档案”（Task 8 之前造邀请也用仓储） | 一致 |
| 7 → 8 | `NewMemberProfileRequest`、`MemberProfileService.create`（接受邀请时新建档案） | 一致 |
| 5、6、7、8 → 11、12 | `openapi.json` 每个接口任务重新导出；`OpenApiContractTest` 的端点清单 33 → 39 → 41 → 47 → 51 | 一致 |
| 9 → 12、16 | `TransactionDefaultsResponse.memberProfileId`、`RecordTransactionRequest.memberProfileId`、`TransactionResponse` 的两个字段、查询参数 `memberProfileId` | 一致 |
| 10 → 12 | 决策 17 的服务端两件在 Task 10、前端一件（F3-U03）在 Task 12 | 一致 |
| 12 → 13、14、15、16 | `currentLedger()`、`search-params.ts` 的 `member`、`proxy.ts` 带查询串的 `x-pathname`、`aFamilyLedger` | 一致 |
| 13 → 14、15、16 | `features/family/api.ts`、`server-api.ts`、`test-fixtures.ts`（`aFamily`、`aMembership`、`anInvitation`）、`family-avatars.tsx` | 一致。`listMemberProfiles` 的 `includeArchived` 参数 Task 16 要用：Task 14 加档案列表时补上 |
| 13 ↔ 14 | `app/(app)/family/page.tsx`（Task 13 留“有家庭”的空壳，Task 14 补齐五块） | 一致 |
| 12、15 → 17 | E2E-18 里“没登录打开邀请链接、登录之后回到加入页”依赖 Task 12 的查询串和 Task 15 的注册页 `next` | 一致 |

核对中没有发现签名对不上的地方。有两处调整：

1. 计划第 1 节“不动的东西”里写着决策 17“等设计评审确认”，已经过时：决策 17 在设计评审里确认了（2026-12-28），计划文字更正。
2. 迁移的编号和任务的次序不一致：Task 1 建 `V0015`，早于 Task 2 的 `V0013` 和 Task 4 的 `V0014`。测试用 Testcontainers，每次从空库按次序跑全部迁移，不受影响。5433 的开发库是持久的，Task 1 之后如果用它起过服务，后来补上的低版本迁移会被 Flyway 的校验拒绝。所以 Task 4 完成之前不在开发库上起接口服务；前端任务（Task 12 起）要起真实的应用时，迁移已经齐了。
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
