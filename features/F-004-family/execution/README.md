# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1（Task 18 的文档同步之后是 v0.2：第 7 节加了 Task 12a、12b 两行） |
| 整体进度 | 已完成 19 个，共 19 个 |
| 提交的范围 | 分支 `feature/f-004-family`，从 `main` 的 `067f89a` 之后起（`f5ad566` 是这个 feature 的第一个提交） |
| PR | [#28](https://github.com/cwowhappy/family-financial-management/pull/28)（`feat: 实现 F-004 家庭与成员`）：2026-12-29 四项检查第一次运行就通过，当天用 squash 合并，`main` 上是 `62511ec`；合并后 `main` 的全量运行第一次就通过（端到端 21 条），见[测试与验收](../testing/README.md)第 1 节 |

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
| 评审人 | 四路只读的子代理评审，各管一个范围：A 接口服务的领域、应用服务和并发；B 接口服务的接口、安全、契约和配置；C 前端；D 文档和横切面（设计第 6 章两张清单、写死的数字、这个 feature 自己的文档），兼作文档同步（Task 18）的评审。每个评审者拿到一份之前延后的事项清单（各任务记录里“留给后面的任务”和“评审结果”里的轻微），逐条判断这条分支里就修、延后到哪个 feature，还是接受不改。代码的三路在文档同步定稿之前先派，文档的一路在 Task 18 提交之后派 |
| 结论 | 通过。四路的结论都是通过：A 轻微 5 条、B 轻微 5 条、C 轻微 5 条、D 轻微 10 条，没有严重和重要的问题。轻微 25 条里改了 6 条，接受 5 条，记进遗留问题的 12 条，1 条只关乎报告的措辞，1 条是文档的惯例（计划表头的版本和进度列，照 F-003 的先例不维护） |
| 修复的问题 | 接口服务（`a68ffc7`）：① `MemberProfileService` 的三个写接口原来每次响应建两遍成员关系到用户的映射、新增接口里那一次用不上，改成建一次传下去；② PROF-I15 里“已经是目标状态时修改时间不变”的断言在冻结的时钟下是重言式，两次比较之间把测试时钟推进 10 毫秒；③ 契约测试 `nullableObjectRefsUseAnyOf` 的名字带上 FAM-I46，按编号核落点的脚本找得到它。前端（`8bc8ae8`、`2683824`）：④ `ShellLedgerSync` 的用例补了只改查询串的导航信号、取数失败、上一次导航的取数晚到三条，替身改成每次返回同一个对象（和真实的 Next 一样），布局测试里核对组件的取数换成替身；⑤ 三个端到端 spec 的文件头里注册限流的旧值“每分钟 20 次”改成“缺省 5、跑端到端的环境 30”，注册预算的算法统一成两个串行分组、全量带重试最坏 29 次（`ci.yml` 和四个文件头一起改，阈值 30 不变）；⑥ E2E-20 末尾乙看首页也断页头没有切换器；⑦ 成员档案的姓名在客户端补“最多 20 个字”的校验（家庭名称的两个表单早就有了）。文档（`e705291`）：⑧ 四处把 Q-43 的默认处理写成 30 项的改成 29 项；⑨ 用例入口第 1 节里验收 26 那句改成过去式 |
| 搁置的发现及理由 | 接口服务：上限常量 10 和 20 三处各存一份（各有用例钉住，收拢的收益小）、记账时对档案状态的核对在账本行锁之外（毫秒级的窗口，和设计 1.7 节接受的交错是同一族）、`Family.change` 对已解散家庭的错误码语义不贴切（纯防御分支）、`FamilyAuthIntegrationTest` 依赖共享上下文里的限流余量、PER-I14 的 403 没有断言正文的形状（PER-I12 已经钉了）——接受，记进遗留问题；邀请码不去全角空格——等产品负责人定；FAM-D11 钉死最后一列——提醒 F-005。前端：有效期至、加入时间的水合闪变和个人账本下带 `member=` 的旧地址——沿用既有口径、不值得加代码，记进遗留问题；端到端里的 antd 内部类名——留到 F-006。文档：清单之外发现的对不上——产品负责人确认过的文档，没有动，列进等确认的清单；计划头部的依据和进度列是写计划时的状态，照 F-003 的先例不维护；WEB-U46 放在第 1 节是对的（任务说明写错了节号） |
| 延后处理的问题 | 和[测试与验收](../testing/README.md)第 3 节的遗留问题是同一份清单（18 条）：F-005（第 11 条），F-006（第 4、6、7、16 的后一半、17 条），等产品负责人定的（第 2 的后半、3、18 条），其余接受 |

## 2. 每个任务的执行记录

每个任务一个小节，标题的编号和计划里的一致。写明下面几项，边执行边记。记录多了，每个任务一个文档，在本节登记索引。

### Task 1：底子：公共的小工具、审计的五个动作、限流的阈值、按标识读用户

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`3f66641` `feat(api): 加上家庭功能要用的审计动作、限流阈值和公共小工具`；评审后补两条轻微 `bfcd3d0` `test(api): 审计动作的迁移测试改用应用的时钟并按用户计数`；格式化 `5f4f0d1` `style(api): 格式化审计动作的迁移测试`（控制者）。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew spotlessApply check` 通过（实现者）。控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check`：第一次 `spotlessCheck` 失败（`bfcd3d0` 只跑了单个测试类、没跑格式化，三处注释的折行），格式化提交之后重跑通过：99 个测试类、1115 条用例，0 失败，结果文件的时间戳是重跑时的，9 个任务真的执行了。新写的用例：`AuditActionsMigrationTest` 1 条（FAM-D12；先拿到行为红：`FAMILY_INVITATION_CREATED` 被旧的 `ck_audit_logs_action` 拒绝）、`AuditLogServiceTest` 5 条、`RateLimitFilterTest` 加 4 条（`check` 和 `accept` 各限 10 次、共用一个计数、带路径参数的也计入）、`BusinessDatesTest` 2 条、`UserEndpointsIntegrationTest` 加 `listByIds` 1 条。
- **评审结果**：通过，没有修复轮。符合要求，严重 0、重要 0、轻微 4：迁移测试用 `OffsetDateTime.now` 取时间、`DELETE FROM audit_logs` 清整张表，这两条顺手改掉（`bfcd3d0`，控制者核过改动，没有再开评审）；`listByIds` 的用例建了两个用户（任务说明写三个，断言强度等价）、审计五条单测的 `@DisplayName` 没有编号可带，记下不改。
- **和计划不一致的地方及原因**：
  1. `UserRepository` 加了 `findByIds`（任务说明只写了 `UserService.listByIds`）：两个测试里实现这个接口的替身（`PasswordResetServiceTest`、`SessionAuthenticationFilterTest`）跟着补了方法，否则编译不过。
  2. `RateLimitFilterTest` 新加的四条在 `@DisplayName` 里借用了 INV-I33、INV-I34 的编号并标明“过滤器部分”：这两个编号完整的接口用例在 Task 8，这里只验过滤器这一层。
  3. `listByIds` 不保证返回的次序，调用方（Task 5、Task 7）自己排。
- **遗留的问题**：无。

### Task 2：`family` 的领域模型、仓储和四张表

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`d71da43` `feat(api): 新增家庭的领域模型、四张表和仓储`；评审后改一行注释 `7fbe647` `docs(api): 更正家庭错误码注释里对设计清单的说法`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew spotlessApply check` 通过（实现者，两次）；控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check` 通过：105 个测试类、1176 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`FamilyTest`（FAM-U01 到 FAM-U17）、`MemberProfileTest`（FAM-U18 到 FAM-U23）、`FamiliesMigrationTest`（FAM-D01）、`FamilyConstraintsTest`（FAM-D02 到 FAM-D10）、`FamilyRepositoryTest`（FAM-D14）、`FamilyLockingTest`（FAM-D15）；迁移和约束的用例先拿到行为红（表还不存在，20 条被拒）。
- **评审结果**：一轮修复后通过。第一轮符合要求，严重 0、重要 1、轻微 5。重要的一条是 `FamilyErrorCode` 的类注释写着“设计 2.5 节的清单里没有 `ACC_ALREADY_MEMBER`”：实现者写的时候设计确实漏了这一行，控制者已经补上（见下面第 1 条），注释改成事实陈述（`7fbe647`，控制者核过改动，没有再开评审）。轻微的五条：FAM-D09 一行的预期和用例的字面不一致（见下面第 2 条）；报告里新建和修改的文件数写反了（已更正）；档案列表“按姓名、再按标识”的排序和两个批量查询的空集合短路没有多行的测试（留给整条分支的评审）；JDBC 造数用 `OffsetDateTime.now`（照现有迁移测试的写法，不参与回读比较）；任务说明里测试的位置自相矛盾（实现放在 `family/` 下，和 `TagsMigrationTest` 一致）。
- **和计划不一致的地方及原因**：
  1. 设计 2.5 节的错误码表漏了 `ACC_ALREADY_MEMBER`（设计 1.2 节 `acceptInvitation` 的规则、`check` 的编排和用例 FAM-U08 都用它）。表里补上这一行，共 14 个；决策 18 里“13 个”改成“14 个”。都是更正，不改变做法：设计升到 v0.2（[设计评审](../design/评审.md)的问题 34）、决策记录升到 v0.2。
  2. 用例 FAM-D09“姓名 21 个字”一行写的是违反 `ck_member_profiles_name`，实际列的类型 `varchar(20)` 在 CHECK 之前就把它拦下，预期改成“被列的类型先拦下”。测试用例升到 v0.2（[用例评审](../test-cases/评审.md)的问题 29）。
  3. 计划的验证命令 `./gradlew test --tests '*family*'` 按全限定类名匹配，包名 `familyfinance` 里就有 `family`，实际跑的是全量套件。计划里这条命令改成按模块的完整包名（Task 2、Task 5、Task 9）。
  4. `shared` 的 `UuidV7Generator` 加了一个静态方法 `next(Instant)`：设计 1.2 节的 `Family.create`、`issueInvitation`、`acceptInvitation` 没有子实体的标识参数，而主键一律要 UUIDv7（数据模型 3.5 节），聚合内部造成员关系和邀请时用它取标识；原来的实例方法改成转发，行为不变。
  5. `LedgersMigrationTest` 的两处跟着改（计划没列）：它原来用随机的家庭标识插家庭账本，`V0013` 给 `ledgers.family_id` 补了外键之后要先插真实的家庭；`ledgers` 索引的期望清单补上 `ix_ledgers_family_id`。
  6. 聚合里加了包内可见的测试辅助：`attachInvitationForTesting`（满员的家庭还挂着一条有效邀请，这个前置状态用公开方法造不出来）、`memberships()`、`invitations()`（断言历史记录用）。
  7. `requireAdmin` 对“不是成员的操作人”抛 `ACC_NOT_A_MEMBER`、对“是成员不是管理员”抛 `ACC_ADMIN_REQUIRED`，和设计 2.5 节两个码的说明一致。
  8. `deleteByFamilyId` 是批量删除（`@Modifying` 的 JPQL），绕过持久化上下文；调用方在同一个事务里不要再把这个家庭的档案当成最新的来读。
- **遗留的问题**：无。

### Task 3：`ledger`：家庭账本的角色、创建、列表和回退

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`1ec800a` `feat(api): 让账本的权限认家庭成员的角色并加上家庭账本的创建和列表`；评审后补两条轻微 `be33cb9` `test(api): 加一条用例守住两个角色枚举同名，更正两处过时的注释`（控制者）。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '*ledger*'` 142 条通过、`./gradlew spotlessApply check` 通过（实现者）。控制者在最终的提交上独立跑 `./gradlew spotlessApply cleanTest spotlessCheck check` 通过：106 个测试类、1192 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`LedgerTest` 加 2 条（FAM-U24、FAM-U25）、`LedgerAccessServiceTest` 加 5 条（PER-U01 到 PER-U04、PER-U07）和 1 条守住两个角色枚举同名的、`LedgerSelectionServiceTest` 加 1 条（PER-U05）、`LedgerServiceTest` 3 条（PER-U06）、`LedgerEndpointsIntegrationTest` 加 4 条（PER-I05 到 PER-I08）；先拿到编译红（96 处“找不到符号”，都是本任务要产出的方法）。
- **评审结果**：通过，没有修复轮。符合要求，严重 0、重要 0、轻微 4：`list` 对选中账本的表查两次（`remembered` 和 `current` 各查一次；补充说明规定的写法，不动）；`FamilyRoleView` 和 `LedgerRole` 靠取值的名字对应，新增角色时两边要同步，否则 `roleIn` 抛异常（`roleIn` 的注释写明，加一条用例守着，`be33cb9`）；PER-U02 只覆盖已删除的家庭账本，个人账本被删除后所有者也没有权限的分支没有用例（留给整条分支的评审）；`Ledger.familyId` 的列注释还写着“families 表到 F-004 才建”，V0013 已经建了表和外键（控制者更正，`be33cb9`）。
- **和计划不一致的地方及原因**：
  1. 任务原文“改哪些文件”列了 `OpenApiContractTest`，补充说明写明端点数不变、不用改：按补充说明执行。它现有的断言（33 个端点、每个 Response 的属性都在 required 里）对两个新字段本来就成立。
  2. `AccountServiceTest` 跟着改了一行（计划没列）：它的替身里手工 `new LedgerResponse(…)`，加了第 9 个参数 `null`（个人账本的 `familyId` 为空）。
  3. `LedgerRole` 的类注释多改一句（任务原文只点了 `OWNER` 的注释）：原句“家庭账本按成员关系有四种角色”和决策 02 矛盾，改成“解析出管理员、成员、只读三种”。
  4. 夹具 `TestFamilies` 的“加成员”原计划在 Task 5 补，本任务就写了（PER-I05 到 PER-I08 的前置要成员）。三个方法：`UUID createFamily(UUID creatorUserId, String name)`、`UUID addMember(UUID familyId, UUID newMemberUserId)`、`UUID createFamilyLedger(UUID familyId, String name, UUID createdBy)`，都返回标识；造数包在事务里，时间从 `Clock` 取。
  5. PER-U06 的用例表写的是替身 `findFamilyLedger(F1)` 返回 `P`；它是单元测试，替身打在仓储的 `findByFamilyId` 上（`findFamilyLedger` 查的就是它），行为等价。
- **遗留的问题**：无。

### Task 4：`bookkeeping`：交易的成员档案列和按账本清数据

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-28。
- **提交**：`0fe8911` `feat(api): 加上交易的成员档案列和按账本清数据的服务`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…bookkeeping.*' --tests '…family.*' --tests '…account.*'` 921 条通过、`./gradlew spotlessApply check` 通过（实现者）。控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check` 通过：107 个测试类、1196 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`TransactionTest` 加 FAM-U26、`TransactionsMigrationTest` 的迁移计数改成按目录核对并加 FAM-D11、FAM-D13、`FamiliesMigrationTest` 的 FAM-D01 收口、新建 `LedgerDataPurgeIntegrationTest`（FAM-D16、TXM-I21）；先拿到编译红（11 处“找不到符号”，都是本任务要产出的方法）。迁移的用例在这一步执行不到，它们的红由事实兜着：起点提交里没有 `V0014`，`transactions` 没有 `member_profile_id` 列。
- **评审结果**：通过，没有修复轮。符合要求，严重 0、重要 0、轻微 1：报告里文件数的笔误（已更正）。
- **和计划不一致的地方及原因**：
  1. 计划“产出的接口”的代码块把 `LedgerDataPurgeService` 写成 `interface`：实现是 `@Service` 的类，和应用层其他服务一致（设计 1.5 节只给了两个方法的签名）。计划的文字更正。
  2. `CategorySetupServiceTest` 跟着改（计划没列）：它的替身实现了 `CategoryRepository` 接口，接口加了 `deleteAllByLedgerId` 之后替身必须跟着补。计划列的 `CategoryTest`、`CategoryServiceTest` 不用改，它们调的是 `Category.change`。
  3. `getMemberProfileId()` 返回 `Optional<UUID>`（可空引用的现有写法）；`existsByMemberProfile` 照 `existsByCategory` 的代码现状实现（JPQL 里 `count`，`> 0` 的比较在实现类里），语义一致。
  4. FAM-D01 收口不写死“15 条”，核对“正式目录的版本从 `0001` 起连续、没有空洞”，另加“版本清单不为空”的断言：实现者首跑时发现 `classpath:` 不带星号查到 0 个文件，空对空会假通过。
  5. 夹具 `TestFamilies` 加 `UUID addMemberProfile(UUID familyId, UUID membershipId, String name)`（`membershipId` 可空；状态正常、关系“其他”、没有出生日期，创建人是家庭的创建人）。
- **遗留的问题**：无。提醒 Task 9：`TransactionService.copyOfBefore` 的“改动前副本”里成员档案现在留空（本任务新参数一律传空），要比对改动前的档案时要把原值带上（TXM-I09）。

### Task 5：家庭的应用服务和接口（上）：创建、当前、修改、成员列表、移除、退出

- **执行人**：实现它的子代理；另两个子代理评审（一路看主代码、契约和夹具，一路把用例逐格对着测试核）。
- **时间**：2026-12-28。
- **提交**：`ce0b7a9` `feat(api): 加上家庭的创建、修改、成员列表、移除和退出接口`；评审后补一条用例和一行断言 `444c21b` `test(api): 补上家庭没有账本时的错误口径和成员列表里另一人的账本断言`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…family.*' --tests '…ledger.*' --tests '…shared.api.*'` 300 条通过、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：集成用例和并发用例写完、实现还没写时，30 条失败都是 404（端点不存在）。控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check` 通过：111 个测试类、1246 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`FamilyEndpointsIntegrationTest` 34 条（FAM-I01 到 I32 里本任务的部分、PER-I15、PER-I16 的第一段和一条“家庭没有账本”的）、`FamilyCreateConcurrencyIntegrationTest` 1 条（FAM-I11）、`FamilyLedgerAccessIntegrationTest` 4 条（PER-I10、PER-I12 到 PER-I14）、`FamilyControllerValidationTest` 9 条（FAM-I07、I08、I19 的边缘部分）、`LedgerEndpointsIntegrationTest` 加 2 条（PER-I04、PER-I09）。
- **评审结果**：一轮修复后通过。主代码那一路符合要求，严重 0、重要 1、轻微 2：`FamilyService` 里“家庭没有账本”抛 `IllegalStateException` 的分支没有用例走到（补一条：夹具建家庭、不建账本，`GET /families/current` 是 500 `INTERNAL_ERROR`，`444c21b`）；`FamilyEndpointsIntegrationTest` 已有 1200 行，后面的任务往里续行时考虑按主题拆文件；集成测试的响应按 `Map` 逐字段断言而不是类型化的对象（可以接受）。测试那一路通过，严重 0、重要 0、轻微 4：FAM-I15 只断言了一侧的 `ledgerId`（补上，`444c21b`）；PER-I12、I14 里“那一笔”用了随机的标识；PER-I14 没有断言正文里没有数据；FAM-I26 把已退出的记录造在第三个家庭——后三条检出力不受影响，不改。40 条用例都有落点。
- **和计划不一致的地方及原因**：
  1. 多了两个响应对象 `MembershipProfileResponse`（`profile` 的 `{ id, name }`）和 `MembershipListResponse`（`{ items }`）：计划只列了四个 DTO，这两个是实现必须的。
  2. 夹具 `TestFamilies` 加了 `issueInvitation`（只生成、不接受，返回邀请的标识）和 `transferAdmin`：FAM-I21、I23、I29 的前置要“已转让”“一条有效邀请”，而转让和邀请的接口到 Task 6、Task 8 才有。计划里写的“加成员、加档案”在 Task 3、Task 4 已经加了。
  3. 几条用例在这个任务里只验一部分，其余留给后面的任务：FAM-I03、FAM-I14 写成可扩展的清单，各任务补自己那段；FAM-I32 用夹具走聚合验库里的事实，接口那一段由 Task 8 的 PROF-I22 验；FAM-I33 末尾、PER-I11 里涉及邀请的两行、FAM-I43 的接口段留给 Task 8。PER-I04 的前置“刚接受邀请”用 `PUT /users/me/current-ledger` 造（夹具的“加成员”不切当前账本）。
  4. FAM-I09 里“所在的家庭已解散”用两条 `UPDATE` 造（解散的接口在 Task 6）。
  5. 冻结的测试时钟下，同一用例里建的两本账本创建时间相同，列表的次序落到标识比较，而 UUIDv7 在冻结时钟下的次序是随机的，FAM-I04 闪失败过；造数之间用 `TestClock.advance` 把时间分开，后面的任务照此。
  6. `FamilyService` 里“成员关系指向的用户不存在”“成员关系指向的家庭不存在”两个防御分支被外键挡住、经接口走不到，不补用例。
- **留给后面的任务**：`MembershipResponse.profile` 是这个项目第一个可空的对象引用，契约里渲染成 `$ref` 加 `type: null`，Task 12 生成前端类型后核一下。
- **遗留的问题**：无。

### Task 6：家庭的应用服务和接口（下）：转让、解散

- **执行人**：实现它的子代理；另两个子代理评审（一路看主代码和契约，一路把用例逐格对着测试核）。
- **时间**：2026-12-28。
- **提交**：`ba84ea5` `feat(api): 加上家庭的转让管理员和解散接口`；评审后控制者顺手改两处轻微 `0e0c73c` `refactor(api): 转让后复用操作人的成员关系装响应，更正两条用例名里的段落说法`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew cleanTest test --tests '…family.*' --tests '…ledger.*' --tests '…shared.api.*'` 320 条通过、`./gradlew exportOpenApi`、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：两个新测试类和两张清单写完、实现还没写时，15 条失败都是 404（端点不存在）。控制者在最终的提交上独立跑 `./gradlew spotlessApply cleanTest spotlessCheck check` 通过：113 个测试类、1265 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`FamilyTransferAndDissolveEndpointsIntegrationTest` 18 条（FAM-I33 到 I37、I39 到 I45、PER-I11 里本任务的部分、两个新端点的 FAM-I01、I02 各两条，另有一条“转让时没有 `membershipId`”的边缘用例）、`FamilyTransferConcurrencyIntegrationTest` 1 条（FAM-I38）；`FamilyEndpointsIntegrationTest` 的两张清单各加两行。
- **评审结果**：通过，没有修复轮。主代码那一路符合要求，严重 0、重要 0、轻微 2：转让之后为了装响应又取了一次操作人的成员关系（控制者改成复用已有的变量）；FAM-I03 的用例名还写着“第一段”而清单已经两段（控制者把 FAM-I03、FAM-I14 两条用例名里的段落说法去掉）。测试那一路通过，严重 0、重要 0、轻微 3：`membershipId` 缺失的明细码测试断言 `NOT_NULL`，和任务说明写的 `REQUIRED` 不同（见下面第 1 条）；同上第二条；新文件和 Task 5 的文件重复了几个常量和小工具（任务说明允许照抄）。所有用例都有落点；FAM-I39 调整了步骤的次序后三格预期仍逐格验到。
- **和计划不一致的地方及原因**：
  1. 控制者的任务说明把请求体里缺 `membershipId` 的明细码写成 `REQUIRED`，是错的：边缘的 Bean Validation 按约束的名字翻成 `NOT_NULL`（接口设计 5.1 节，和 `transactionDate` 的先例一致），`REQUIRED` 只用于缺查询参数、请求头和应用服务里的条件必填。实现者按先例做，评审者对着标准核过。
  2. 用例 FAM-I39 的步骤把成功的那次写在前面，预期又要求后两种失败时“家庭、账本都没有变化”——解散成功之后再调解散得到的不是用例预期的码。测试按“两次失败在前、成功在后”写，三格预期都验到；用例的步骤列在文档同步时更正。
  3. 用例放进新文件 `FamilyTransferAndDissolveEndpointsIntegrationTest`（计划写的是往 `FamilyEndpointsIntegrationTest` 里补）：Task 5 的评审指出那个文件已有 1200 行，续行时按主题拆。原文件只往 FAM-I03、FAM-I14 两张可扩展的清单各加两行。
  4. 多了 `DissolveFamilyResponse`（没有字段的记录，承载 `{}` 的响应）：`ResponseEntity<Void>` 的正文是空的，不是 `{}`。
  5. 留给 Task 8 的三段：FAM-I33 末尾（转让之后生成邀请的 403 和 201）、PER-I11 里涉及生成邀请的两行、FAM-I43 里“接受别的家庭的邀请”的接口那一段（这里用夹具走聚合验）。FAM-I01、I02 的汇总表（PER-I01、I02）在 Task 11。
- **遗留的问题**：无。

### Task 7：成员档案的应用服务和接口

- **执行人**：实现它的子代理；另两个子代理评审（一路看主代码、仓储和契约，一路把用例逐格对着测试核）。
- **时间**：2026-12-29。
- **提交**：`3453d8d` `feat(api): 加上成员档案的管理接口`；评审后控制者补一行断言 `d077a52` `test(api): 对正常的档案再取消归档时也断言修改时间不变`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…family.*' --tests '…ledger.*' --tests '…shared.api.*'` 368 条通过、`./gradlew exportOpenApi`、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：用例写完、实现还没写时 21 条失败（端点不存在是 404；仓储的档案列表还是按姓名排的旧次序）。控制者在最终的提交上独立跑 `./gradlew spotlessApply cleanTest spotlessCheck check` 通过：115 个测试类、1313 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`MemberProfileEndpointsIntegrationTest`（PROF-I01 到 I21、I23、PER-I15 和 PER-I16 的第二段、六个端点的 FAM-I01、I02 各一条、一条只读成员的）、`MemberProfileControllerValidationTest`（边缘的参数校验）、`FamilyRepositoryTest` 加档案列表次序的用例；`FamilyEndpointsIntegrationTest` 的两张清单各加成员档案的行。
- **评审结果**：通过，没有修复轮。主代码那一路符合要求，严重 0、重要 0、轻微 2：`create` 里传给装响应的成员映射永远用不上、三个写方法各把同一个映射建了两次（整洁问题，留给整条分支的评审）。测试那一路通过，严重 0、重要 0、轻微 1：PROF-I15“对正常的再取消归档”那一格没有像对称的那格一样断言修改时间不变（控制者补上，`d077a52`）。
- **和计划不一致的地方及原因**：
  1. 档案列表的次序：设计 2.3 节要求状态正常的在前、已归档的在后，各自按创建时间、标识；Task 2 的仓储三个查询共用的排序是按姓名、标识（设计 1.3 节没有规定仓储的次序）。`findByFamilyId` 改成设计的次序，`findByIds`、`findByMembershipIds` 不变。
  2. 只读的成员：设计 1.3 节写“管理员和成员都能做”，权限矩阵 GR-05 的只读一列里管成员档案是假。五个写接口对只读的成员是 403，列表照常；这个 feature 不给任何人赋只读的角色，用例表里没有对应的行，写了一条不带编号的用例（用 `JdbcTemplate` 改角色造前置）。
  3. 控制者的任务说明里 `list` 的编排写错了一步（“一次 `findByMembershipIds`”返回的是档案，拿不出成员的用户）；按设计 1.3 节做：取家庭、从成员关系取用户标识、一次 `listByIds`。
  4. 多了两个响应对象 `MemberProfileListResponse`、`MemberProfileMemberResponse`（`member` 的 `{ userId, nickname, username }`）；`NewMemberProfileRequest` 计划里列了，Task 8 用。
  5. 用例 PROF-I15 的步骤次序和 FAM-I39 同类：按能覆盖全部预期格的次序写（取消归档、归档回去、对已归档的再归档、取消归档、对正常的再取消归档）；用例的步骤列在文档同步时更正。
  6. `FamilyRepositoryTest` 加了 `@Import(TestClockConfig.class)`：次序用例要拨时钟，那个类里现有的用例时间都取自注入的时钟。
  7. 写方法的响应里绑定的档案也带 `member`（设计 2.3 节“没有绑定时为空”），用例没有钉这一格。
- **留给后面的任务**：PROF-I13 里响应的 `memberProfileName`（Task 9）；PROF-I22（Task 8）。
- **遗留的问题**：无。

### Task 8：邀请：生成、查看、校验、接受

- **执行人**：实现它的子代理；另两个子代理评审（一路看主代码、聚合的改动和契约，一路把用例逐格对着测试核）。
- **时间**：2026-12-29。
- **提交**：`17f9b5c` `feat(api): 加上邀请的生成、查看、校验和接受`；评审后补用例和一处规范化 `8598293` `test(api): 补上换生成器的邀请用例和接受邀请时已是成员的分支`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…family.*' --tests '…ledger.*' --tests '…shared.api.*'` 426 条通过、`./gradlew exportOpenApi`、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：生成器的单元用例编译不过（类还不存在）；集成用例写完、实现还没写时 35 条失败都是 404。按计划的要求，先用“作废和新增放在同一步”的写法跑 INV-I05，实证撞了 `ux_invitations_family_active`（500），样本在报告里，再改成两步保存。控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check` 通过：119 个测试类、1373 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`InvitationCodeGeneratorTest`（INV-U01、U02）、`InvitationEndpointsIntegrationTest`（INV-I01 到 I36、PROF-I22、PER-I15 的第三段、一条本家庭成员接受自家邀请的）、`InvitationConcurrencyIntegrationTest`（INV-I31、I32）、`InvitationControllerValidationTest`、`FamilyTest` 加聚合两步保存的单元用例；`FamilyTransferAndDissolveEndpointsIntegrationTest` 补上 Task 6 留下的三段；`FamilyEndpointsIntegrationTest` 的两张清单各加邀请的行。
- **评审结果**：一轮修复后通过。两路都指出一条重要：INV-I08（换生成器的替身、第一次返回库里已有的码）没有写用例，`InvitationService` 查重重试的分支因此没有测试走到（补上，`8598293`）。主代码那一路另有轻微 4：规范化里 `toUpperCase()` 没带 `Locale.ROOT`（顺手改）；`accept` 在锁下重判时对本家庭成员的 `ACC_ALREADY_MEMBER` 分支没有用例（补一条，`8598293`）；10 个成员、20 个档案的上限常量在服务、聚合、`MemberProfileService` 三处各存一份（留给整条分支的评审）；报告里两处笔误（已更正）。测试那一路另有轻微 2：PROF-I22 的“接受之后取列表”只查了库（补经接口取列表，`8598293`）；INV-I16、I27 造“已使用”的码时按状态取全局最新的一条（断言不依赖是哪一条，不改）。
- **和计划不一致的地方及原因**：
  1. 聚合的 `Family.issueInvitation` 拆成 `beginInvitationIssue`（操作人是管理员、人数没到上限、作废现有的有效邀请）和 `completeInvitationIssue`（加一条新的）两个方法，原方法保留为依次调这两个：应用服务要在两步之间 `saveAndFlush`（设计 1.2 节末段），合在一个方法里插不进刷新。
  2. `accept` 的次序是接受邀请、保存家庭并刷出、绑定档案保存、切换账本：控制者的任务说明把“绑定档案、保存档案”写在“保存家庭”之前，那样档案的插入会先于成员关系的插入、撞 `fk_member_profiles_membership_id`。实现者的次序是对的。
  3. 新建档案直接用聚合建（`MemberProfile.create` 加 `bind`），不经 `MemberProfileService.create`：后者要按当前用户再找家庭、再锁一次行，而这时成员关系刚插入。
  4. 多了 `InvitationProfileResponse`（`unboundProfiles` 的项）；`InvitationAcceptRequest` 的 `profileId`、`newProfile` 是可空引用。
  5. 满员家庭挂着有效邀请的前置（INV-I19、I29）用 SQL `INSERT` 造：满员之后聚合的公开方法造不出这个状态（和 Task 5 用 `UPDATE` 造已解散的家庭同类）。
  6. 夹具 `TestFamilies` 的 `addMember`、`issueInvitation` 内部改成两步保存，签名不变。
- **留给后面的任务**：`InvitationAcceptRequest` 的两个可选字段在前端生成的类型（Task 15）。
- **遗留的问题**：无。

### Task 9：交易带成员档案：规则、请求响应、查找、默认值

- **执行人**：实现它的子代理；另两个子代理评审（一路看主代码、单元测试和契约，一路把集成用例逐格对着测试核）。
- **时间**：2026-12-29。
- **提交**：`56fa357` `feat(api): 让家庭账本里的交易带上成员档案并支持按成员筛选`；评审后补一条用例 `1115d02` `test(api): 钉住家庭账本里编辑转账时的成员取值`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…bookkeeping.*' --tests '…family.*' --tests '…shared.api.*'` 954 条通过、`./gradlew exportOpenApi`、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：`TransactionMemberProfileIntegrationTest` 写完、实现还没写时 20 条里 19 条失败。控制者在最终的提交上独立跑 `./gradlew cleanTest spotlessCheck check` 通过：120 个测试类、1395 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`TransactionMemberProfileIntegrationTest`（TXM-I01 到 I20 和一条编辑转账的）、`TransactionFilterTest` 加 `memberProfileIds`、`TransactionControllerValidationTest` 和 `TransactionServiceTest` 跟着补；`MemberProfileEndpointsIntegrationTest` 的 PROF-I13 补上响应里 `memberProfileName` 的断言；F-002、F-003 的交易用例补个人账本的成员为空的断言，原有的断言没有放宽。
- **评审结果**：一轮修复后通过。主代码那一路符合要求，严重 0、重要 1、轻微 2：家庭账本里编辑转账时成员取编辑人绑定的档案，这个分支没有用例（补一条，`1115d02`）；记账时多一到两次按主键读账本（可以接受）；`MemberProfileAccess` 两处防御分支几乎不可达（不补）。测试那一路通过，严重 0、重要 0、轻微 3：幂等键的清理漏了两个账号前缀、TXM-I15 的合计没有核两位小数（都顺手改了，`1115d02`）；成功路径的状态码靠响应字段间接钉住（不改）。
- **和计划不一致的地方及原因**：
  1. 账本的类型按 `LedgerResponse.familyId` 非空判，没有用计划写的 `getLedger(ledgerId).type()`：`LedgerType` 在 `ledger.domain`，`bookkeeping` 的应用层引不了（架构规则）。`Ledger` 只有个人和家庭两个公开工厂，类型和 `familyId` 一一对应。
  2. 家庭账本里编辑一笔转账时成员取编辑人绑定的档案：请求里带不了成员（转账带成员是 `UNEXPECTED`），设计 1.5 节写“固定是本人绑定的档案”，用例没有钉这一格。控制者裁决按操作人取。
  3. `MemberProfileAccess` 是 `@Service` 的类（计划的代码块写的是 `interface`，同 Task 4 的裁决）。
  4. 用例 TXM-I03 的前置写“`Pz` 里的一笔流水”，预期却是 `TXN_MEMBER_PROFILE_NOT_USABLE`，两者矛盾；测试按预期落在家庭账本上执行。用例的前置格在文档同步时更正。
  5. FAM-D11 的断言“已有行都是空”收窄到个人账本（设计 3.2 节：个人账本的流水这一列永远是空）；用例的预期格在文档同步时更正。
  6. FAM-I28 的编辑请求补上原来的成员档案（家庭账本里编辑必须带）。
- **遗留的问题**：无。

### Task 10：F-003 留下的两个服务端改动和一个注释

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-29。
- **提交**：`da3dc6a` `fix(api): 让标签按拼音排序并拒绝挂在已隐藏的分类下`；评审后控制者改一处用例名 `f083717` `test(api): 标签列表的用例名改成按拼音序排`。
- **测试的命令和结果**：在 `services/api` 里 `./gradlew test --tests '…bookkeeping.*'` 653 条通过、`./gradlew spotlessApply check` 通过（实现者）。先拿到红：F3-U01、F3-U02、F3-I01 三条新用例按预期失败，其余全过。控制者在最终的提交上独立跑 `./gradlew spotlessApply cleanTest spotlessCheck check` 通过：120 个测试类、1398 条用例，0 失败，结果文件的时间戳是重跑时的。新写的用例：`TagEndpointsIntegrationTest` 加 F3-U01、`CategoryPolicyDomainServiceTest` 加 F3-U02、`CategoryWriteEndpointsIntegrationTest` 加 F3-I01。
- **评审结果**：通过，没有修复轮。符合要求，严重 0、重要 0、轻微 1：TAG-I04 的用例名还写着“按名称排”（控制者改成“按名称的拼音序排”，`f083717`）。
- **和计划不一致的地方及原因**：
  1. TAG-I04 的样本两种排法结果一样，只改了断言的注释；拼音序由 F3-U01 的新用例钉住。
  2. F3-U02 写成独立的测试方法，没有并入 `CategoryPolicyDomainServiceTest` 里现有的表驱动用例（那一组的用例名只覆盖其余的错因）。
- **留给后面的任务**：F3-U01 的前端部分（页面上的标签一栏也是这个次序）在 Task 16 收尾的真实应用核对里看；《代码规范》3.6 要不要补一句在文档同步（Task 18）。
- **遗留的问题**：无。

### Task 11：接口服务的收尾：登录状态、跨站、契约清单、全量检查

- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-29。
- **提交**：`81097e8` `test(api): 覆盖家庭接口的登录状态、跨站和契约清单`；评审后控制者补三处轻微 `a575610` `test(api): 家庭接口汇总用例的断言带上接口的位置`。
- **测试的命令和结果**：三条汇总用例第一次运行就是绿的（前面各任务的单条用例已经在了，这个任务是汇总，如实记录）：`./gradlew test --tests '…family.FamilyAuthIntegrationTest'` 3 条通过；`./gradlew cleanTest spotlessCheck check jacocoTestReport` 通过，121 个测试类、1401 条用例（实现者）。控制者在 `81097e8` 上独立跑同样的命令通过：121 个测试类、1401 条用例，0 失败，结果文件的时间戳是重跑时的；领域层有分支的 23 个类最低 92.9%（`Transaction`），`family.domain` 的四个是 `Family` 98.1%、`MemberProfile` 95.8%、`Invitation` 和 `InvitationCodeGenerator` 100%；整体行 98.2%、分支 94.8%。控制者补轻微之后又跑了一遍 `./gradlew spotlessApply cleanTest spotlessCheck check jacocoTestReport`：同样 121 个测试类、1401 条通过。新写的用例都在新建的 `family/FamilyAuthIntegrationTest.java`：一张 18 个接口的表（方法、路径、写的合法正文），PER-I01 没有登录都是 401、PER-I02 必须先改密码都是 403 `ACC_PASSWORD_CHANGE_REQUIRED`、PER-I03 14 个写接口带外站 `Origin` 和 `Sec-Fetch-Site: cross-site` 都是 403 `FORBIDDEN`、正文只有错误的四个键、四张家庭表的行数前后不变。
- **评审结果**：通过，没有修复轮。严重 0、重要 0、轻微 3：① `Content-Type` 的注释把“带 JSON 的内容类型”说成过同源过滤器的前提，其实过滤器对不带内容类型的请求本来就放行（`java.net.http` 的客户端也不自动补这个头），三条用例的行为不受影响，注释改成真实的原因（控制者改）；② 三条用例先收齐响应再循环断言，失败时分不清 18 个里是哪一个，断言带上方法和路径，并把写接口的个数钉成 14（控制者改）；③ 实现者报告里限流的账把另一个 Spring 上下文里的 2 次算了进来，本类所在的上下文里实际是 6 次、低于 10，结论不变，只关乎报告，代码不动。
- **和计划不一致的地方及原因**：
  1. 任务原文把 `OpenApiContractTest.java` 和 `openapi.json` 列在要改的文件里：核对后契约清单已经是 51 个（Task 5 到 8 依次加到 39、41、47、51），`./gradlew exportOpenApi` 重导出后工作区没有变化，两者都没有改。
  2. FAM-I03 这个任务没有重写：不带 `Sec-Fetch-Site` 的那一半由 Task 5 到 8 在 `FamilyEndpointsIntegrationTest.crossSiteWritesAreRejected` 里分四段写全，评审者数过恰好是 14 个写接口，和设计 2.1 到 2.3 节逐个对得上。
  3. PER-I01、PER-I02 和前面任务里各接口自己的 401、必须先改密码的用例（FAM-I01、FAM-I02、FAM-I13、PROF-I01 等）重复：这是用例入口第 5 节的设计（全部接口共用的汇总加各接口自己的单条），不是问题。
- **留给后面的任务**：接口服务的 144 条接口用例（FAM-I 45、INV-I 36、PROF-I 23、TXM-I 21、PER-I 16、F3 的 3 条）在测试源码里都有落点；`git diff main` 列出的测试文件里没有直接取系统时间的写法。前端任务（Task 12 起）在本机的整套环境里核对：接口服务的 jar 起在 8080（`local` 配置，5433 的开发库，注册限流调到每分钟 30），Flyway V0001 到 V0015 已经应用。
- **遗留的问题**：无。

### Task 12 的前置修正（计划之外，控制者插入）：契约里可空的对象引用写成 anyOf

- **为什么插入**：Task 12 的第一个实现者按任务说明核 `MembershipResponse.profile` 生成的类型时停下报告：`pnpm gen:api` 把契约里 `{"$ref": …, "type": "null"}` 的可空对象引用生成成不可空的类型（`MembershipProfileResponse`），`MemberProfileResponse.member` 同样。原因是 swagger-core 2.2.55 在 OpenAPI 3.1 下对标了 `nullable = true` 的对象引用生成 `$ref` 旁边挂一个 `type: null`（swagger-core 的已知问题 #5077、#5115、#5160，springdoc 的 #3138、#3275）；按 JSON Schema 2020-12 这是交集语义，什么都不满足，`@hey-api/openapi-ts` 0.99.0 又忽略 `$ref` 的兄弟键。计划的缺口：这是项目里第一次出现可空的对象引用，计划里没有一步核对生成的类型。
- **决定**：契约里可空的对象引用统一写成 `anyOf` 两支（`$ref` 一支、`type: null` 一支），OAS 3.1 下生成器都认的形式；不改任何接口的响应 JSON、不改设计 2.1、2.3 节的字段表、不改 DTO 的类型，只在文档生成的最后一步改写。控制者先在仓库外用同一个生成器离线核过：这个形式生成的是 `MembershipProfileResponse | null`、`MemberProfileMemberResponse | null`。这是实现层面的修正，不是产品或设计的取舍，所以没有停下来问；《接口契约》要不要补一句，留给文档同步（Task 18）先列给产品负责人。
- **执行人**：实现它的子代理；另一个子代理评审。
- **时间**：2026-12-29。
- **提交**：`71450b1` `fix(api): 契约里可空的对象引用写成 anyOf`；评审后控制者补四处轻微 `d19c70c` `test(api): 可空引用改写器的用例补响应头并把断言收紧`。
- **做了什么**：新建 `shared/api/NullableRefSchemas`（遍历 components 的全部 schema 和路径里内联的参数、请求体、响应、响应头，把“`$ref` 且类型恰为 null”的节点换成 `anyOf` 两支，`description` 留在 `anyOf` 上）；`config/OpenApiConfig` 加一个 `OpenApiCustomizer` 的 bean 调它；两个 DTO 的 javadoc 补一句；`openapi.json` 重新导出，diff 只有两处。
- **测试的命令和结果**：先红后绿。`NullableRefSchemasTest` 7 条（任务说明点名的情形，加一条“引用旁边还有别的类型的不动”）；`OpenApiContractTest` 加一条：线上文档里两处都是 `anyOf` 两支、两支各自只有一个键，并用一份独立的全树遍历断言整份文档里不再有 `$ref` 和 `type: null` 并存（改写器漏掉的位置这条断言能查到）。实现者的全量检查 `./gradlew cleanTest spotlessCheck check` 通过，122 个测试类、1408 条。控制者在 `71450b1` 上独立跑 `./gradlew cleanTest spotlessCheck check jacocoTestReport` 通过：122 个测试类、1408 条、0 失败；补轻微之后又跑一遍 `./gradlew spotlessApply cleanTest spotlessCheck check jacocoTestReport`：122 个测试类、1409 条、0 失败，结果文件的时间戳都是各自重跑时的；领域类最低仍是 92.9%，整体行 98.2%、分支 94.4%（改写器在 `shared.api`，不在设门槛的范围内）。控制者另在 `apps/web` 里跑了 `pnpm gen:api`：`types.gen.ts` 里是 `profile: MembershipProfileResponse | null`、`member: MemberProfileMemberResponse | null`（核完还原，留给 Task 12 生成提交）；按这个提交重启的接口服务，线上文档也是这个形式。
- **评审结果**：通过，没有修复轮。严重 0、重要 0、轻微 4：① 响应头的分支没有测试执行过，补了一条；② `$ref` 旁 `types=[string, null]` 的理论边角会丢掉 string，改成只认类型恰为 null 的形态，别的不动、由契约用例报出来；③ 单测的嵌套和内联用例只断两支、不核 `$ref` 的目标，契约用例的 `containsEntry` 太宽，都收紧了；④ 兄弟键只保留 `description`，接受（现在两处没有别的兄弟键，任务说明也只要求 `description`）。评审者另用 python 读 `openapi.json` 交叉核对：违规 0 个，文档里 80 个 `$ref` 都在改写器走到的位置里；并用 `javap` 反汇编 swagger-core 2.2.55 证实了实现者探到的序列化行为（3.1 的序列化只认 `types` 集合）。
- **留给后面的任务**：用例表加一条（契约里可空的对象引用写成 `anyOf`）、计划第 7 节的对照表和《接口契约》的句子，都在文档同步（Task 18）里做。

### Task 12：前端的外壳：导航、切换器、回退的提示、地址栏的参数

- **执行人**：实现它的子代理（第一次被卡住、前置修正之后续做、再做修复轮的是同一个）；另两个子代理分别评审主代码和测试。
- **时间**：2026-12-29。
- **提交**：`303b545` `feat(web): 加上导航的家庭项、账本的切换器和切回个人账本时的提示`；评审后一轮修复 `3b34dcf` `fix(web): 评审后的修复：改密码页的守卫、切换器的状态、F3-U03 的组合地址`。前置修正见上一节 Task 12a（`71450b1`、`d19c70c`）。
- **测试的命令和结果**：前端七项检查（`pnpm gen:api` 之后 `format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`）。实现者：先红（37 个失败、334 个通过，都是新行为缺失）后绿，`303b545` 上 61 个测试文件、371 条；修复轮 2 条先红（改密码守卫的循环、切换器的旧选中项）后绿，`3b34dcf` 上 61 个文件、376 条。控制者独立跑：`303b545` 上七项的退出码全是 0（61 个文件、371 条），`3b34dcf` 上七项的退出码全是 0（61 个文件、376 条）；两次 `gen:api` 之后工作区都没有变化。新写的用例：`AppShell.test.tsx`（WEB-U01、WEB-U30 到 U33）、`search-params.test.ts`（WEB-U41）、`LedgerOverview.test.tsx`（WEB-U42）、`proxy.test.ts`（WEB-U45）、`TransactionFilters.test.tsx`（F3-U03）；修复轮在 `auth.test.ts`、`server-api.test.ts` 各补一条。
- **真实运行的应用里看到的**：实现者用接口注册的账号在 3100 端口打开 `/` 和 `/transactions`：都是 200，导航六项、有“家庭”（Task 13 才有这个路由，这个任务里点了是 404），只有一本账本时页头只有账本的名称，首页的类型显示“个人账本”。控制者给冒烟账号用接口建了家庭“核对之家”之后：页头变成切换器，显示“核对之家（家庭）”（家庭的标记是文字后缀），首页的类型一行显示“家庭账本”并带“全体成员可见”。修复轮：实现者和控制者各用一个被运维命令重置过密码的账号核对——修复前的构建上 `/change-password?next=%2F` 每次 307 到 `next` 更长的地址（循环），修复后 200、页面有改密码表单和“要先改密码”的提示、跟随后 0 次重定向；实现者把密码改掉之后 `/` 200。临时密码只在本机的临时目录里，没有进仓库和报告。
- **评审结果**：两路都是“修复后通过”，一轮修复之后主代码复审通过。主代码：严重 1——`x-pathname` 带查询串之后 `requireUser` 里“在改密码页上就不再重定向”的守卫拿整串精确比较，必须先改密码的用户落在 `/change-password?next=…` 会无限重定向，改不了密码也进不了应用（控制者在真实应用里复现了；修法是只比较 `?` 之前的路径，`next` 仍带完整的路径）；重要 1——`LedgerSwitcher` 的选中项是初始化一次的本地状态，账本在另一个标签页或设备上切换之后本页刷新时下拉还显示旧的（修法是挂载处加 `key={ledger.id}`，注释改成实际成立的说明）；轻微 1——`proxy.test.ts` 现有那条改了请求地址，接受。测试：重要 1——F3-U03 带别的条件时地址是 `/transactions?q=…&range=all` 的组合情形没有断言，补了一条；轻微 5——F-003 和 F-004 的 WEB-U30 在同一个测试文件里撞名、`currentLedger` 抛错的分支没有用例、回退提示失败不重试没有用例等，前三条顺手改了，PUT 的正文在替身的边界上断言是项目的约定，不改。
- **和计划不一致的地方及原因**：
  1. 前置修正 Task 12a（上一节）：计划里没有“契约变了之后核对生成的类型”这一步，第一次派活被卡住后插入。
  2. `lib/auth.ts` 不在任务原文的文件清单里：评审找出的那条守卫是 `x-pathname` 改成带查询串之后唯一受影响的用法，修在这个文件里。
  3. `proxy.test.ts` 现有“请求头里有当前的路径”那条的请求地址从不带查询串的 `/settings/account?tab=sessions` 改成 `/settings/account`：任务原文要求原样保留再加一条，但旧行为的断言在新行为下必然失败，改请求地址是它能继续成立的唯一改法。
  4. 家庭账本在切换器里的标记用文字后缀“（家庭）”而不是 `Tag`：实现者定的，真实应用里看过。
- **留给后面的任务**：切换和回退提示的端到端形态在 Task 17 的 E2E-18、E2E-19 里走。F-001 的改密码端到端用例（E2E-05）在本机整条跳过（没有临时密码），这条守卫的回归现在只有单测和这次的真实应用核对守着；Task 17 收尾时可以在本机用运维命令造一个临时密码，把 E2E-05 也跑一遍。
- **遗留的问题**：无。

### Task 13：家庭页（没有家庭时）和创建、编辑家庭

- **执行人**：实现它的子代理（修复轮是同一个）；另两个子代理分别评审主代码和测试。
- **时间**：2026-12-29。
- **提交**：`a715bc5` `feat(web): 加上家庭页的创建家庭、编辑家庭信息和凭邀请码加入的入口`；评审后一轮修复 `a709a5d` `fix(web): 评审后的修复：编辑保存后回到展示、未知头像回落、邀请码规范化挪出客户端模块`；控制者补一处复审指出的小毛病 `d03b3be` `fix(web): 图标集查键改用 Object.hasOwn`。
- **测试的命令和结果**：前端七项检查。实现者：先红（7 个新测试文件因模块还不存在而失败，376 个旧用例全过）后绿，`a715bc5` 上 68 个测试文件、405 条；修复轮两处先红（家庭信息保存后不回到展示、未知头像渲染为空）后绿，`a709a5d` 上 68 个文件、409 条。控制者独立跑三次：`a715bc5` 上 68 个文件、405 条，`a709a5d` 上 68 个文件、409 条，`d03b3be` 上 68 个文件、409 条，七项的退出码都是 0，`gen:api` 之后工作区都没有变化。新写的用例：`app/(app)/family/page.test.tsx`（WEB-U02 的页面、WEB-U08、U09 的“家庭信息”这一块、WEB-U43）、`CreateFamilyForm.test.tsx`（WEB-U03、U04、U05 和 WEB-U44 的第一个表单）、`EditFamilyForm.test.tsx`（WEB-U15 和 WEB-U44 的第二个表单）、`JoinByCodeCard.test.tsx`（WEB-U06）、`family-avatars.test.tsx`（WEB-U07）、`FamilyInfo.test.tsx`（WEB-U08、U09 的“家庭信息”这一块，U15 的“成员没有编辑”）、`server-api.test.ts`。
- **真实运行的应用里看到的**：实现者在 3100 端口用页面上的表单创建家庭“张家”（选了头像）：两张卡片变成家庭信息，页头变成两项的切换器（“张家（家庭）”），编辑表单预填正确；修复轮里又建了一个不选头像的家庭“李家”：默认头像显示出来，编辑表单的头像下拉不再显示原始键名，改名保存后自动回到展示形态，`GET /families/current` 返回新名字。控制者：没有家庭的账号打开 `/family` 是 200，显示“创建家庭”和“查看邀请”“邀请码”两张卡片；有家庭的账号是 200，显示“核对之家 · 我是管理员 · 成员 1 / 10 · 档案 1 / 20 · 编辑”，两张卡片消失。“查看邀请”跳到的 `/join` 到 Task 15 才有，现在是 404，预期如此。
- **评审结果**：测试一路通过（严重 0、重要 0、轻微 7：WEB-U04、U15 各自的“成功后刷新”断言落在 WEB-U44 的用例名下、`listMemberProfiles(false)` 的请求地址没有断言、邀请码“只提示不硬校验”没有守卫用例等，前三条顺手改了，其余接受）。主代码“修复后通过”（严重 0、重要 4、轻微 2），一轮修复后复审通过：家庭信息点“编辑”保存成功后不回到展示形态（`editing` 没人复位，加 `onSaved` 回调）；`familyAvatar()` 对未知键返回 `undefined`、不回落 `default`（契约里 `avatar` 是不带枚举的字符串）；`createFamily` 的正文类型是手写的，没用生成的 `CreateFamilyRequest`；`normalizeInvitationCode` 从 `"use client"` 的组件文件里导出，Task 15 的服务端页面复用会撞客户端引用的边界；`default` 头像在编辑表单的下拉里显示原始键名、跳转地址里的 `code` 没过 `encodeURIComponent`（两条轻微，都改了）。复审顺带指出 `familyAvatar` 用 `in` 判键会命中原型上的属性（存成 `toString` 之类的值时渲染出垃圾），控制者改成 `Object.hasOwn`，F-003 的 `categoryIcon` 是同样的写法，一并改了。
- **和计划不一致的地方及原因**：
  1. 新建 `features/family/invitation-code.ts`（邀请码规范化的纯函数，不加 `"use client"`）不在任务原文的文件清单里：评审指出它不能留在客户端组件里导出。
  2. 接口模块 `features/family/api.ts` 在这个任务里一次写全（设计 2.1 到 2.3 节里客户端要调的 17 个接口，`GET …/invitations/active` 由服务端取），任务原文把它列在 Task 14 的文件里：控制者的任务说明要求 Task 13 写好，Task 14 只补服务端取数。
  3. `features/family/test-fixtures.ts` 多加了一个 `aMemberProfile`（任务原文列的是 `aFamily`、`aMembership`、`anInvitation`）：控制者的任务说明要求一并建好，Task 14 要用。
- **留给后面的任务**：Task 14 新建 `features/family/relationship-names.ts`（与本人关系的中文，Task 15 的加入页也用），加 `listMemberships`、`getActiveInvitation` 的服务端取数；实现者报告里“页头切换器里的账本名不随家庭改名变”是需求规格补充说明第 28 条的设计（账本的名称在 F-005 由管理员改），不是问题。**（随 F-005 作废，2026-12-30 标注）**：`LedgerService.renameFamilyLedger` 已随 F-005 落地（它的决策 16、需求第 7 条），家庭改名时家庭账本同步改名，该现象已经消失，上面引用的补充说明第 28 条随之作废；切换器读账本接口，前端无需改。
- **遗留的问题**：无。

### Task 14：家庭页（有家庭时）：成员、邀请、成员档案、退出与解散

- **执行人**：实现它的子代理（修复轮是同一个）；另两个子代理分别评审主代码和测试。
- **时间**：2026-12-29。
- **提交**：`78f4342` `feat(web): 加上家庭页的成员、邀请、成员档案、退出与解散`；评审后一轮修复 `c9580f0` `fix(web): 评审后的修复：档案表单换目标时重挂载、页面接线的断言`。依赖 `qrcode.react@4.2.0` 随 `78f4342` 加进 `package.json` 和锁文件（锁文件只多了这一个依赖）。
- **测试的命令和结果**：前端七项检查。实现者：先红（10 个测试文件因模块还不存在失败，7 个用例因行为未实现失败）后绿，`78f4342` 上 76 个测试文件、457 条；修复轮两条先红（换编辑目标后表单里还是上一个档案的值）后绿，`c9580f0` 上 76 个文件、461 条。控制者独立跑两次：`78f4342` 上 76 个文件、457 条，`c9580f0` 上 76 个文件、461 条，七项的退出码都是 0，`gen:api` 之后工作区都没有变化。新写的用例：`app/(app)/family/page.test.tsx`（WEB-U08、U09、U18 和退出、转让两条接线的断言）、`MemberList.test.tsx`（WEB-U14）、`InvitationPanel.test.tsx`（WEB-U10 到 U13）、`MemberProfileList.test.tsx`（WEB-U21、U22）、`MemberProfileForm.test.tsx`（WEB-U20、U23、WEB-U44 的第三个表单）、`LeaveFamilyButton.test.tsx`（WEB-U17）、`TransferAdminForm.test.tsx`（WEB-U16）、`DissolveFamilyForm.test.tsx`（WEB-U19）、`relationship-names.test.ts`、`server-api.test.ts`。
- **真实运行的应用里看到的**：实现者用管理员和成员两个账号在 3100 端口打开 `/family`，在页面上点过“生成邀请”“新增档案”“归档”“移除成员”，成员账号退出家庭；手机扫码这一步做不了，复制按钮和转让、解散没有点（报告里如实写了）。控制者用接口造数据（管理员的“核对之家”发出邀请，另一个账号经 `check`、`accept` 加入）后看页面源码：管理员视角是五块——家庭信息（“成员 2 / 10 · 档案 2 / 20 · 编辑”）、成员（成员行上有“移除”）、邀请（有邀请时显示 4 位分组的邀请码、“复制邀请码”、`/join?code=…` 的链接、有效期至、“重新生成”；没有邀请时是“生成邀请”）、成员档案（两行，各“编辑、归档、删除”）、退出与解散（“管理员要先转让管理员，才能退出家庭”，转让的下拉和“确认转让”，解散的名称输入和“确认解散”），没有“退出家庭”的按钮；成员视角是四块——没有邀请块、行上没有“移除”、家庭信息没有“编辑”、有“退出家庭”。二维码和“扫码打开邀请链接”不在服务端渲染的源码里，客户端挂载后才渲染。
- **评审结果**：两路都是“修复后通过”，一轮修复之后主代码复审通过。主代码：重要 1——成员档案的就地表单换编辑目标、或从“新增”切到“编辑”时不重挂载，antd 的表单里留着上一个目标的值，保存会用 A 的数据整体替换 B 的档案（加 `key`，点“编辑”时清掉“新增”的状态，补两条修复前跑红的用例）；轻微 1——`FamilyInfo` 里“到 Task 14 再补”的注释过时。测试：重要 1——页面把个人账本的 id、本人成员关系的 id 交给退出、解散、转让组件的接线没有断言（补了页面级的替身和两条断言）；轻微 5——WEB-U18 的编号没进用例名、有效期至的格式和二维码的尺寸没有锁、U16、U19、U20 的正文没有整正文比较、Task 13 的一条反向断言在替换时丢了，都改了。复审的两条备案：页面测试对接口模块是整模块替身（现有用例不触发其余导出）；“编辑开着时行上的归档仍可点”是交互上的取舍，见遗留的问题。
- **和计划不一致的地方及原因**：
  1. 出生日期用文本输入加字符串校验，没有用 `DatePicker`（任务原文写的是“照交易日期的做法”，交易日期就是文本输入）：实现者按任务原文做的，和 F-003 的遗留第 10 条一起等日期控件的决定。
  2. 家庭已满且还有有效邀请时只禁用了“生成邀请”，“重新生成”没有禁用、由接口报错：设计 4.3 只写了“家庭已满 10 人时按钮不能点”，指没有邀请时的那一块；接受。
  3. 新建了 `features/family/relationship-names.ts`（与本人关系的中文和选项）、`features/family/components/use-family-action.ts`（动作的钩子）：任务说明允许实现者定名字和要不要抽。
- **留给后面的任务**：邀请、退出、转让、解散的端到端形态在 Task 17 的 E2E-18 到 E2E-20 里走。
- **遗留的问题**：成员档案的编辑表单开着时，列表行上的“归档”“删除”仍然可以点（归档之后刷新，表单还开着，已归档的也能编辑，设计允许；删除之后表单变成什么形态没有核过）。留给 F-006 打磨时决定要不要在表单开着时禁用行上的动作。

### Task 15：加入页；登录和注册带着回到加入页

- **执行人**：实现它的子代理；另两个子代理分别评审主代码和测试；控制者补三处轻微。
- **时间**：2026-12-29。
- **提交**：`2b56e20` `feat(web): 加上加入页，登录和注册之后带着邀请码回来`；评审后控制者补轻微 `c8438b3` `refactor(web): 加入表单的二选一改成显式守卫，用例补规范化和昵称的判别力`。
- **测试的命令和结果**：前端七项检查。实现者：先红（5 个测试文件、6 条用例，都是行为未实现）后绿，`2b56e20` 上 79 个测试文件、488 条。控制者独立跑两次：`2b56e20` 上 79 个文件、488 条，`c8438b3` 上 79 个文件、488 条，七项的退出码都是 0，`gen:api` 之后工作区都没有变化。新写的用例：`app/(public)/join/page.test.tsx`（登录保护、`code` 和昵称交给表单的接线、WEB-U27 的入口）、`features/family/components/JoinFamilyForm.test.tsx`（WEB-U24 到 U28、WEB-U44 的第四个表单）、`app/(public)/register/page.test.tsx`、`features/auth/components/RegisterForm.test.tsx`、`LoginForm.test.tsx`（WEB-U29：`next` 的传递和回跳）、`lib/auth.test.ts`（没登录打开 `/join?code=…` 转去登录页、`next` 带着查询串的组合形态）。
- **真实运行的应用里看到的**：实现者用浏览器走完两条链路——未注册的被邀请人打开邀请链接，转到登录页（“注册”链接带着 `next`），注册之后回到加入页看到“十五家”，绑定“小十”加入，首页提示“已加入 十五家”；已注册的另一个账号登录之后回到加入页。顺带核到“已在别的家庭”的文案、`unboundProfiles` 为空时“绑定”不能选且默认选“新建”、新建档案的姓名预填昵称。控制者：未登录打开 `/join?code=ABCD-EFGH` 被 307 到 `/login?next=%2Fjoin%3Fcode%3DABCD-EFGH`，登录页的“注册”链接是 `/register?next=%2Fjoin%3Fcode%3DABCDEFGH`；已登录不带 `code` 显示“邀请码不能为空”和“去家庭页”；带 `code` 时服务端渲染的 HTML 只有“正在核对邀请…”，`check` 在客户端发、结果回来后才显示家庭名称。
- **评审结果**：两路都通过，没有修复轮。主代码：严重 0、重要 0、轻微 1——`JoinFamilyForm` 里 `profileId ?? ""` 是走不到的兜底，控制者改成显式的守卫。评审对实现者两条担心的判断：`check` 在客户端发在设计 4.9 节的分工之内（改成服务端取数反而让所有用户共用一个限流桶），可接受；有效期至复用 Task 14 的 `formatInvitationExpiry` 是对的（`formatDateTime` 的格式不是 `YYYY-MM-DD HH:mm`，是控制者补充说明的那半句写错了）。测试：严重 0、重要 0、轻微 6——U28 的 `accept` 正文里 `code` 的规范化没有判别力（入参换成 ` abcd-efgh `，控制者改）、页面把昵称交给表单的断言用的昵称和夹具的缺省值相同（换成不同的值，控制者改）、新建档案那条用例没在自己的用例里断言提示和刷新、`code` 是数组时没有用例、失败之后再点一次没有断言、有效期至的格式（Task 14 的修复轮里 `InvitationPanel.test.tsx` 已经有形状断言）；后四条接受。
- **和计划不一致的地方及原因**：
  1. `lib/auth.test.ts` 不在任务原文的文件清单里：加了一条锁 WEB-U29 第一格组合形态的守卫用例（红阶段即过，锁现状）。
  2. 生成的 `InvitationAcceptRequest` 里 `profileId`、`newProfile` 是可选的键（不是必现的可空字段），正文只带在用的那一个，和接口的集成测试一致（都没有是 `REQUIRED`、都带了是 `UNEXPECTED`）。
  3. 加入页的 `check` 在客户端发：设计 4.9 节允许客户端调 2.1 到 2.3 节的接口，见评审结果。
- **留给后面的任务**：无。
- **遗留的问题**：无。

### Task 16：交易页面的成员：记账、编辑、详情、列表、筛选

- **执行人**：实现它的子代理；另两个子代理分别评审主代码和测试；控制者补五处轻微（另两处是报告里的记数，在这份记录里更正）。
- **时间**：2026-12-29。
- **提交**：`358bec4` `feat(web): 让家庭账本里的记账、编辑、详情、流水和筛选带上成员`；评审后控制者补轻微 `d358c98` `refactor(web): 筛选栏已归档的成员也按拼音排，用例改整正文比较并补位置的断言`。
- **测试的命令和结果**：前端七项检查。实现者：先红（8 个测试文件、23 条用例，都是行为未实现）后绿，`358bec4` 上 80 个测试文件、513 条。控制者独立跑两次：`358bec4` 上 80 个文件、513 条，`d358c98` 上 80 个文件、513 条，七项的退出码都是 0，`gen:api` 之后工作区都没有变化。新写的用例：`features/family/profile-sort.test.ts`（2 条）、`RecordTransactionForm.test.tsx`（WEB-U34、U35、U36 各几条）、`TransactionDetail.test.tsx`（WEB-U36 到 U39）、`TransactionList.test.tsx`（WEB-U39）、`TransactionFilters.test.tsx`（WEB-U40、U35 的筛选栏半格）、四个页面的 `page.test.tsx`（取数的路径、调用清单、接口查询串、登录保护）、`TransferForm.test.tsx` 并进既有提交用例的 WEB-U38 两条断言。评审指出实现者报告里三处记数写错（红阶段失败的是 24 条不是 23 条，记一笔页 10 条全倒；Task 15 之后的基线是 79 个文件、488 条，不是 492 条；本任务净增 25 条不是 21 条），以这里的为准。
- **真实运行的应用里看到的**：实现者用浏览器核对——家庭账本的记一笔页在“资金账户”之后有必选的“成员”、预选默认的档案、选项按拼音排；流水页筛选栏有“成员”多选，行里账户之后显示成员姓名，带着 `member` 条件的地址能回填、列表只剩这一笔、行链接的 `next` 里编码着 `member`；详情页“成员”一行在“账户”之后，编辑表单选中的是这一笔的成员；编辑流程不改字段直接保存，更新接口回 200、回到带条件的列表，再用接口核对这一笔只有 `updatedAt` 变了；转账页没有“成员”；切回个人账本之后记一笔、流水、筛选、详情、编辑表单都没有“成员”。控制者：接口在家庭账本里记一笔成员为“小核对”的支出之后，管理员（当前是家庭账本）的记一笔页、流水页的筛选栏、详情和编辑表单都有“成员”，行里显示“小核对”；成员（已切回个人账本）的记一笔页和流水页都没有“成员”；个人账本下打开家庭账本那一笔的详情是 500——F-002 起就是“取不到这一笔不吞错误、交给 Next 的错误边界”（`20019f6` 的页面注释），不是这次引入的，记在遗留问题里。补轻微之后用新的生产构建又把三个页面打开了一遍（都是 200）。
- **评审结果**：两路都通过，没有修复轮。主代码：严重 0、重要 0、轻微 2——筛选栏“成员”多选里已归档的一组没有按拼音排（设计 4.7 节的原文是“各自按姓名的拼音排”，控制者的补充说明漏了“各自”，实现者照补充说明做没错），控制者改成两组都排并在夹具里加了第二个已归档的档案；三个页面里 `undefined as MemberProfileResponse[] | undefined` 的写法重复三处，控制者改成 `Promise.resolve<MemberProfileResponse[] | undefined>(undefined)`。测试：严重 0、重要 0、轻微 5——WEB-U34、U37 的正文断言是逐字段的，改成整正文比较（照 Task 14 修复轮定下的口径：接口对不认识的键是拒，逐字段抓不到多带的键）；WEB-U35 并进既有用例的两个半格编号只在注释里，写进用例名；“成员”在“资金账户”之后只在用例的标题里，补了按 `label` 元素先后次的断言；报告里三处记数的更正见上。评审对实现者担心的判断：更新接口回 200 是对的（204 是删除接口的，补充说明里的“应回 204”是控制者写错了）；家庭账本下没有从页面表单真提交一笔、没有真把成员换成别的档案——这两条有替身用例锁着，接受。
- **和计划不一致的地方及原因**：
  1. `features/family/profile-sort.ts` 不在任务原文的文件清单里：按姓名的拼音排的函数是纯函数、既不给客户端组件用也不碰 antd，照计划第 2 节的分工放在 `features/family/` 下，记一笔页和筛选栏两处共用（补充说明点名要的）。
  2. 记账和筛选的成员选项按拼音排（`Intl.Collator("zh-CN")`，设计 4.7 节明文规定），家庭页的档案列表照设计 2.3 节按接口给的顺序渲染，两处口径并存是有意的。
  3. 实现者做真实应用核对时，ZCode 应用内浏览器的常规点击在这些页面上超时，改用页内的程序化点击完成（Task 14 也是）；现有端到端用例用 Playwright 自己的 locator 点击在持续集成和本机都通过，是那个工具的现象，不是应用的。已写进 Task 17 的补充说明。
- **留给后面的任务**：端到端用例（Task 17）要用的页面文字——记一笔页和筛选栏的“成员”都在“资金账户”之后，成员多选没选时显示“全部成员”，详情页“成员”一行在“账户”之后，流水行里成员的姓名在账户之后。
- **遗留的问题**：
  1. 在个人账本下打开家庭账本里某一笔的详情（或随便一个不存在的编号）是 500（Next 的错误边界），不是 404：F-002 的设计就这么定的，这个分支没有新增同类路径（加入页和家庭页在接口 404 时显示提示）；要不要改成 `notFound()` 留给 F-006 收尾时定。
  2. 筛选栏的成员多选只锁了一个已归档档案的形态的真实数据（开发库里“核对之家”只有一个已归档档案），两个已归档档案的次序只有替身用例。

### Task 12b 的前置修正（计划之外，控制者插入）：站内导航时也能看到回退提示，页头跟着切回个人账本

- **执行人**：实现它的子代理；另两个子代理分别评审主代码和测试；控制者补轻微，并在真实运行的应用里另做了一轮核对。
- **时间**：2026-12-29。
- **提交**：`08521a3` `fix(web): 站内导航时也让页头跟上回退，被移除的成员下一次导航就看到提示`；评审后控制者补轻微 `8bc8ae8` `test(web): 站内导航核对的用例补齐四条分支，注释写明取舍`。
- **起因**：Task 17 的实现者照用例原文写 E2E-19，是红的——成员乙被移除后点导航“流水”，页面段立刻换成个人账本的流水，但页头还是家庭账本的切换器，提示“家庭账本已无法访问，已切换到个人账本”不出现，要等下一次整页加载。原因是 Next.js 的部分渲染：站内导航只重新渲染页面段，布局段（页头、切换器、`LedgerFallbackNotice`）被复用、不重新取数。设计 4.6 节假设导航时布局交来的 `fellBackToPersonal` 会从假变真，实际不变。这不只是少弹一次提示：页面按个人账本取数、页头却说家庭账本，十三个客户端组件靠上下文里的账本去写接口，用户可能在这种错位下操作。控制者裁决“实现补、不改用例”（验收 52 的“下一次操作时提示、页面切到个人账本”是要守的），作为 Task 12 的修正插进来。
- **做法**：外壳 `AppShell` 里加一个不渲染内容的客户端组件 `ShellLedgerSync`，用 `usePathname`、`useSearchParams` 盯每一次导航（跨路由的、只改查询串的）和整页加载，之后客户端取一次账本列表（`GET /api/v1/ledgers`，不在限流清单里），`currentLedgerId` 和上下文里的当前账本不一致就 `router.refresh()` 一次——布局重新取数，页头按新的账本渲染，`LedgerFallbackNotice` 照旧盯着布局交来的标志弹提示、调 `PUT /users/me/current-ledger`。用 `useRef` 记“这一轮已经刷过”，刷新之后上下文更新成一致时复位，刷新解决不了的不一致不再调第二次（防循环）；取数失败忽略，下一次导航再核；上一次导航的取数晚到时按过期的结果不刷新（`cancelled`）。另一个标签页里切换了账本、页头不更新的老问题也靠它。
- **走错的一步**：控制者最初定的做法是新建 `app/(app)/template.tsx`，让模板在每次导航时取当前账本交给同步组件比较。实现者动手前核实发现：模板的客户端实例每次导航确实重挂载，但服务端组件在站内导航时**不重新渲染**，交来的值是上一次整页加载或刷新的旧值、恒等于上下文里的当前账本，永远比不出不一致；探针同时证明 `router.refresh()` 确实让布局和页面全部重新取数、只改查询串的导航不重挂载模板。控制者据此改成上面的做法（不建模板），代价是每次导航多一次客户端的 `GET /api/v1/ledgers`，一致时零刷新。
- **测试的命令和结果**：前端七项检查。实现者：先红（`ShellLedgerSync` 不存在、接线用例 0 次调用；`family.spec.ts` 里 E2E-19 红在“提示不可见”）后绿，`08521a3` 上 81 个测试文件、517 条；`family.spec.ts` 修之前 1 过 1 红 1 没跑，修之后 3 条通过。控制者补轻微之后在 `8bc8ae8` 上七项检查退出码都是 0，81 个文件、520 条（新用例 `ShellLedgerSync.test.tsx` 6 条：WEB-U46 的不一致刷一次、一致不调、不循环，加上只改查询串的导航信号、取数失败、晚到的旧结果；`AppShell.test.tsx` 加一条接线用例；`layout.test.tsx` 给核对组件的取数换成替身）。
- **真实运行的应用里看到的**：实现者核了三件事——被移除的成员点导航“流水”，这一次导航就看到提示、切换器消失、页头变成“我的账本”、流水是个人账本的，接口侧 `fellBackToPersonal` 从真变假，再刷新不再提示；停在流水页改关键词点“查询”（只改查询串），同一次导航也看到提示和切换器消失；正常情形连续导航每次恰好一次客户端的 `GET /api/v1/ledgers`、零 `refresh`，另一个会话切换账本后这边下一次导航页头两个方向都跟上。控制者用一段不进仓库的 Playwright 脚本在生产构建上（3100）另核了三种导航形态：停在带查询串的流水页点导航“流水”（同路径、查询串被去掉——实现者报告里一次没能复现的疑点，干净环境下不复现）、改关键词点“查询”（只改查询串）、停在账户页点导航“流水”（跨路由），三种都在那一次导航看到提示、切换器消失、页头是“我的账本”，刷新后不再提示；正常情形三次导航没有 `refresh`（没有 POST 的 RSC 请求）。
- **评审结果**：两路都通过，没有修复轮。主代码：严重 0、重要 0、轻微 7——刷新解决不了时本轮放弃重试的取舍、同地址重复导航时 `useSearchParams` 的引用是否变化没验证（漏核时下一次有变化的导航必然补核）、取数失败静默、切换器切换账本和刷新之间点导航会多发一次无害的刷新、回退窗口里提交的 403 文案不解释移除（文档里提一句）、布局测试里核对组件走真 `apiClient`、每导航多一次取数的代价口径。控制者做了其中两处（取舍写进组件注释；布局测试换成替身），其余接受或记进遗留问题。测试：严重 0、重要 0、轻微 3——`cancelled` 和取数失败两条分支没有用例、只改查询串的导航信号没有用例、一致路径的“恰好一次”没有在 settle 之后钉死且 `useRouter`/`useSearchParams` 的替身每次渲染返回新对象；三条都由控制者补了。
- **和计划不一致的地方及原因**：
  1. 这个任务不在计划里：端到端的用例找出了实现的缺陷，照 `features/README.md` 第 6 条“实现有问题回到对应的任务修，不在用例里绕”插进来；计划第 7 节的对照表加一行（文档同步时做）。
  2. 设计 4.6 节的机制描述不成立（布局在站内导航时不重新取数），文档同步时更正；用例表新增 WEB-U46（外壳每次导航之后的核对），同样在文档同步时补。
  3. 做法从“模板里比较”改成“外壳里客户端取数比较”，见上面“走错的一步”。
- **留给后面的任务**：文档同步（Task 18）改设计 4.6 节、用例表加 WEB-U46、计划第 7 节加 Task 12b 一行；端到端的环境要给邀请和登录两个限流留余量（Task 17 已做）。
- **遗留的问题**：
  1. 被移除的成员如果不导航、直接在原页面点保存：写入带着旧的账本标识，被接口以 403 拒绝并显示说明，回退的提示要等到下一次导航才出现。验收 52 的“保存”这一格在这个窗口里是“拒绝加说明”，不是“提示并切换”；窗口只有一次导航那么长，记进测试与验收的遗留问题。
  2. 每次导航（含整页加载）多一次客户端的 `GET /api/v1/ledgers`；不一致被修复的那次导航再多一次。
  3. 刷新解决不了的不一致本轮不重试（页头会停在旧的账本上，直到下一次取来一致的导航或整页加载）。

### Task 17：端到端用例；持续集成的注册限流调到 30

- **执行人**：实现它的子代理；另两个子代理分别评审主代码和测试；控制者补轻微，并独立重跑了端到端。
- **时间**：2026-12-29。
- **提交**：`62cb604` `test(web): 加上家庭与成员的三条端到端用例`；评审后控制者补轻微 `2683824` `test(web): 端到端预算的注释统一成一个算法，成员档案的姓名补长度的校验`（成员档案姓名的校验是整条分支评审的前端一路指出的，顺手一起改了）。
- **测试的命令和结果**：实现者：先红（E2E-18 的选择器在家庭页同时命中“成员”和“成员档案”两卡的行，按卡片标题分开后转绿；E2E-19 照用例原文是红的，转入 Task 12b）后绿。`pnpm test:e2e family.spec.ts` 3 条通过；全套 `pnpm test:e2e` 共 21 条：18 条通过、3 条跳过（E2E-05、E2E-09、E2E-10 本机没有临时密码和整套环境），0 失败、0 重试；全套前后库里的用户 61 → 71，差 10，和预算对得上（本机 11 次注册尝试，E2E-03 故意用错邀请码的那一次计数不建用户）；故意让最后一条失败、`--retries=1` 只跑这个文件的那一轮，用户 35 → 40，差 5 = globalSetup 1 次 + 分组两遍各 2 次，实证了串行分组整组重跑时 `beforeAll` 再注册，设计 5 节“分组最多跑四遍、最坏 2 + 3 × 2 = 8”的算法成立。`format`、`format:check`、`lint`、`typecheck` 退出码都是 0。控制者在 `8bc8ae8`（前端）和接口服务 `a68ffc7` 的 jar 上独立重跑：`family.spec.ts` 3 条通过，全套 18 条通过、3 条跳过，用户 89 → 102；补跳过的那一次运行（自己起 3000 的前端、设 `E2E_BASE_URL`、用运维命令给 `e2e_reset` 造临时密码并设 `E2E_TEMP_PASSWORD`，临时密码只放在 /tmp 的私有文件里、用完删了）：19 条通过、2 条失败——E2E-05 通过，E2E-09 要反向代理（Caddy）写的 `cache-control: no-store`，E2E-10 记下的来源地址是没缩写的 IPv6 环回 `0:0:0:0:0:0:0:1`（本机用 Next 的转发代替反向代理、它到接口服务走 IPv6；F-001 起就是这样，持续集成的整套环境里来源是网桥网关所以从没暴露），这两条只能在持续集成的整套环境上执行。补轻微（E2E-20 末尾多一条断言）之后又跑了一遍：`family.spec.ts` 3 条通过，全套 18 条通过、3 条跳过；单元测试 81 个文件、521 条（成员档案的姓名多了一条用例）。
- **真实运行的应用里看到的**：三条用例本身就是在生产构建上用 Playwright 的常规 locator 点击走完整链路：创建家庭、登记档案、生成邀请、没登录的上下文打开邀请链接再登录回到加入页、绑定档案加入、添加账户、退出；再加入、按成员筛选、被移除后的回退提示；新建档案加入、转让管理员、退出、解散。
- **评审结果**：两路都没有严重问题，没有修复轮，注释由控制者改。主代码：严重 0、重要 1、轻微 4——三个 spec 的文件头写着“注册有每分钟 20 次的限流”是旧值（缺省 5、跑端到端的环境 30），控制者改了；“带重试最坏 27”和括号里的加项对不上，控制者把算法统一成两个串行分组三条用例先后各失败一次时最多各跑四遍、全量最坏 29 次（`ci.yml` 和四个 spec 的文件头一起改，阈值 30 不变）；`ci.yml` 里登录次数的估算偏低、浏览器上下文只在成功路径关闭、成员下拉的断言碰到 antd 的内部结构——后三条接受。测试：严重 0、重要 0、轻微 3——`accounts.spec.ts` 文件头里“带重试最坏 27”的括号各加项合计只有 10（family 那一项要写成每重跑一遍加 2、最多三遍加 6）、E2E-20 末尾乙看首页没像甲那样断页头没有切换器、成员下拉的预选断言依赖 antd 的内部结构（和 F-002 遗留的选择器一起留到 F-006）。前两条控制者改了。主代码：见本节末尾。
- **和计划不一致的地方及原因**：
  1. 插入了 Task 12b（E2E-19 照用例原文是红的），见上一节。
  2. 限流的配置比计划多两处：计划只说注册限流 20 → 30；执行中发现 `family.spec.ts` 的串行分组整组重跑时两遍的 12 次邀请校验和接受落进同一个 60 秒窗口、超过默认的 10（量注册次数那一轮实证过一次 429），全套一轮 15 到 18 次登录带重试没有余量、两次运行隔 50 秒撞出过一次 429。持续集成的 `.env.ci` 里加 `APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE=30`、`APP_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE=60`，`deploy/compose.yaml` 加登录限流的透传一行（默认 20 和接口服务一致，生产不受影响）。文档同步时《部署架构》4.1 节跟着改。
  3. 注册预算的注释计划只点了三处，`e2e/support.ts`、`e2e/global-setup.ts` 的文件头也带着旧数，一起改了。
  4. 控制者的说明里两处写错，被实现者纠正：`pnpm test:e2e family` 在本机会因为工作目录名含 Family 而跑全套，只跑一个文件要写 `family.spec.ts`；“21 条通过、3 条跳过”应为“共 21 条：18 条通过、3 条跳过”。
  5. 本机接口服务的登录限流是默认的每分钟 20 次，两次全套运行要隔 60 秒以上（后来本机的 jar 按持续集成的口径配成 60）。
  6. 预算的算法：计划和决策 16 写合并后的全量带重试最坏 27 次，只把 `family.spec.ts` 的串行分组按最多跑四遍算；`categories-and-search.spec.ts` 也是串行分组，一样算进去是 29 次。各处注释统一成 29，阈值 30 不变，文档同步时设计和决策记录跟着改。
- **留给后面的任务**：文档同步（Task 18）改《部署架构》4.1 节的三个限流值和 `ci.yml` 一致；设计 5 节的预算说法核对一遍。
- **遗留的问题**：
  1. E2E-09、E2E-10 只能在持续集成的整套环境上执行（要 Caddy 写的响应头和真实的来源地址），F-001 起就这样。
  2. 本机的转发走 IPv6 时接口服务记下的来源地址是没缩写的 `0:0:0:0:0:0:0:1`（E2E-10 的正则不认），只是记法不好看，F-001 起的行为，记给 F-006 打磨时看。
  3. `family.spec.ts` 里成员列表的行、成员下拉的预选用到了 antd 的内部类名（两卡的行文本相撞、Select 的选中文字和输入框是兄弟节点），和 F-002 遗留的选择器一起留到 F-006。

### Task 18：文档同步

- **执行人**：文档的同步由一个子代理完成；评审由另一个子代理做，兼作整条分支评审的文档一路（范围 D：设计第 6 章两张清单逐格、写死的数字复算、新写的句子对着代码）。评审指出的轻微由控制者改（实现者已结束）。
- **时间**：2026-12-29。
- **提交**：`07d39f2` `docs: 同步 F-004 涉及的文档`（28 份文档，其中 17 份升了版本）；控制者的 `e705291`（评审之后更正两类）。
- **测试的命令和结果**：实现之后和控制者改完之后各跑了 `python3 scripts/check-docs.py`：四项核对通过，退出码都是 0（100 份文档、767 个相对链接、42 个实体、模块表 70 个归属）。`check-plan-coverage-repo.py`：自动化 246 条、手工 8 条、总数 254，计划里没有落点的用例是无；`check-case-anchors.py`：246 条在测试源码里都找得到，没有重复的编号。`apps/web` 的 `pnpm format:check` 通过（`apps/web/README.md` 受 prettier 检查）。评审者也独立跑过一遍。只改文档，没有跑构建和测试。
- **改了什么**：按技术设计第 6 章两张已确认的清单，加上这个 feature 自己的文档（照 `features/README.md` 第 6 条）：
  - 已确认的文档（第一张清单）：《接口契约》v0.8（2.2 节乐观锁那一行、2.3 节路径表补一行、第 3 章补 F-004 一节：18 个接口和新加的字段、参数）；《数据模型》v0.7（3.9 节写成评估结论：家庭账本下的交易也不加 `version`，理由是决策 10；第 5 章登记七张表）；《总体架构》v0.6（3.3 节 `family` 一行、3.7 节记一笔的第 6 步补“核对成员档案”、3.8 节 `BusinessDates`）；《安全设计》v0.7（4.1 节第 6 条、审计的五个家庭动作、邀请限流）；《部署架构》v0.6（4.1 节三个限流的环境变量、默认值和持续集成里的值）；问题与澄清记录 v0.13（Q-43：6 个产品规则的决定、29 项默认处理、两张清单的逐项结论）；F-004 需求规格 v0.2（验收 26 的措辞）；《00-总览》v0.3 和《账号、家庭与账本》v0.3（状态图加注；6 处更正）；《数据库规范》v0.3（表名的示例）；《接口设计》v0.4（模块码清单、家庭规则的错误码用 `ACC`）；两个代码库的 README 和 `CLAUDE.md`。
  - F-003 留下的（第二张清单）：《代码规范》v0.7（3.5 第 5 条的例外、3.6 第 2 条按架构规则的口径写全、新增“可选的布尔用包装的 `Boolean`”一条；4.3 第 4 条和 `CLAUDE.md` 补“用了 antd 的组件必须标 `"use client"`”）；F-003 的技术设计 v0.7（标签按拼音序、`checkParent` 核父分类的状态、两个日期都清空时视同“全部日期”）；F-001 测试与验收第 36 行的编号更正；F-002 用例 WEB-U11 加注；F-002 测试与验收的遗留问题表里 F-003 已处理的各条标成已处理；`services/api/README.md` 模块 13 的职责补标签；`docs/technical/README.md` 一览的版本号跟到实际。
  - 这个 feature 自己的文档：用例表 v0.3（FAM-I39、PROF-I15、TXM-I03、FAM-D11 四条更正，新增 FAM-I46 和 WEB-U46，自动化 244 变 246）；设计 v0.3（文末新增修订记录，一行一条：Task 8、9、12、12a、12b、17 的更正，4.6 节整段改成 `ShellLedgerSync` 的做法）；决策记录 v0.3（决策 19 新增，决策 16 补执行时的调整）；计划 v0.2（第 7 节加 Task 12a、12b 两行，预算统一成 29）。
- **评审结果**：通过，一路，严重 0、重要 0、轻微 10。评审者把设计第 6 章两张清单逐格对着提交核过（没有清单之外的改动），写死的数字全部复算（接口 18 个对 `openapi.json`、迁移 15 个、用例 246/8/254 和各文件的条数、注册预算 10/17/13/29 按冒烟标记独立复算成立），新写进技术文档的句子逐句对着代码（记一笔的次序、五个审计动作名、限流的键名和三个环境里的值、`shared` 的三处、`FamilyErrorCode` 的 14 个码全是 `ACC_`、`anyOf` 两支）。轻微里现在改的一类是数字：设计第 6 章的表、计划 Task 18 一节、需求评审两处把 Q-43 的默认处理写成“30 项”，实际数出来是 29 项（需求规格第 3 章第 7 到 35 条），`e705291` 改了这四处，顺手把这个 feature 用例入口第 1 节里“验收 26 写的都是 403，随文档同步更正”改成过去式。其余轻微都是清单之外、等产品负责人确认的，列在下面。
- **和计划不一致的地方及原因**：
  1. 实现者对任务说明有三处偏离，评审和控制者都认为对：FAM-I46 的依据写成“设计 2.1、2.3 节；决策 19”（任务说明写的“接口设计第 5 章”是错误码那一章，对不上可空引用的写法）；WEB-U46 放在第 1 节 WEB-U45 之后（任务说明写“第 2 节”，而 WEB-U45 本来就在第 1 节，WEB-U46 是单元用例）；Q-43 里默认处理按数出来的 29 项写（任务说明、设计和计划都写 30）。
  2. 决策记录没有修订记录节，v0.2 那次升版本没有留下记录；这次只在头部升到 v0.3，没有补 v0.2 的历史行（设计在这次补了修订记录节，含 v0.2 的行）。
- **清单之外发现、没有改的**（都等产品负责人确认，确认之后在单独的文档 PR 里更正）：
  - `standards/README.md` 规范一览的版本号落后（代码规范写 v0.2，实际 v0.7；接口设计 v0.3 对 v0.4；数据库规范 v0.2 对 v0.3）。
  - F-003 测试与验收的遗留问题表里，F-004 已经处理的第 1、2、3、4、14、15 条还标着“等产品负责人定”。
  - F-003 设计 2.4 节错误码表里 `CAT_PARENT_NOT_USABLE` 一行的说明没有涵盖“父分类须状态正常”（1.2 节这次补了）。
  - 《接口契约》里没有“可空的对象引用写成 `anyOf` 两支”这一句（决策 19 的影响里写明留给产品负责人）。
  - 两份产品规格头部“依据”行里的《00-总览》还是 v0.2（这次升到 v0.3）；模块文档的依据行普遍滞后，是系统性的。
  - 计划头部的“依据”写技术设计 v0.1、测试用例 v0.1（写计划时的版本，和用例入口的依据表一个口径），第 3 节的进度列全是“未开始”：控制者的判断是不改，进度看这份执行记录（F-003 的计划也是这样）。
- **留给后面的任务**：Task 19 写测试与验收、整体评审一节；清单之外的提案在 PR 合并之后问产品负责人。

### Task 19：收尾：整条分支的评审、执行记录、测试与验收、PR

- **执行人**：控制者。
- **时间**：2026-12-29。
- **提交**：`c3ce345` 写[测试与验收](../testing/README.md)；之后的一个提交记这一节和整体评审。
- **测试的命令和结果**（最后一次全量，在 `07d39f2` 上，之后的提交只改文档）：接口服务 `./gradlew cleanTest spotlessCheck check jacocoTestReport` 通过，122 个测试类 1409 个用例，0 失败、0 错误、0 跳过（`cleanTest` 之后结果文件的时间戳都是这一轮的）；覆盖率整体行 98.2%、分支 94.6%，有分支的 23 个领域类里最低的 `Transaction` 92.9%。前端七项检查（`gen:api` 之后 `format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`）退出码都是 0，81 个测试文件 521 个用例；`pnpm audit --audit-level high` 加官方源的地址跑（本机配的镜像没有审计接口），高危 0、中危 1（F-001 的遗留问题 8）。端到端全套 `pnpm test:e2e` 21 条：18 条通过、3 条跳过，0 失败、0 重试，开发库的用户 127 → 137。`python3 scripts/check-docs.py` 四项核对通过。新测试里没有拿系统时钟做断言的（43 处 `OffsetDateTime.now` 都在 JDBC 造数里、只写不读，整条分支评审的 A 路逐处核过）。数字和落点都记在测试与验收第 1 节。
- **真实运行的应用里看到的**：收尾时控制者用一段不进仓库的 Playwright 脚本在生产构建上（3100 端口，接口服务的 jar 是 `a68ffc7` 的）补核了 Task 14 的实现者没有点的几处：编辑家庭、编辑状态正常的档案、编辑已归档的档案，都是不改字段直接保存——三个更新接口都回 200、正文和原来的一致，表单收起、回到展示形态，接口侧家庭的名称、档案的状态和出生日期都没有变；“复制邀请码”“复制链接”把邀请码和 `/join?code=…` 的链接写进了剪贴板，没有“请手动复制”的提示；二维码在客户端挂载后渲染出来。脚本头两次失败都是脚本自己的定位写宽了（解散表单里也有一个叫“家庭名称”的输入框；建家庭时自动给创建人建的“本人”档案也在列表里），不是应用的问题。
- **评审结果**：见上面的整体评审。
- **和计划不一致的地方及原因**：
  1. PR 的编号、四项检查和合并之后 `main` 上的全量运行，要合并之后才能填进“执行总览”和测试与验收，照 F-003 的做法放在合并之后单独的文档提交里。
  2. 真实运行的应用里核的编辑流程比各任务的实现者点过的多两条（编辑家庭、编辑已归档的档案）：照收尾的惯例，每条编辑流程都得不改字段直接保存走一遍。
- **遗留的问题**：没有新增，都在测试与验收第 3 节。
