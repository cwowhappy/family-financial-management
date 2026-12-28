# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.2 |
| 日期 | 2026-12-29 |
| 状态 | 已通过（2026-12-28） |
| 依据 | 技术设计 v0.1、测试用例 v0.1 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：用户创建家庭、用邀请码把家人拉进来；家庭有一本全体成员共享的账本，成员在页头切换个人账本和家庭账本；家庭账本里记的流水带成员档案，可以按成员筛选；成员档案、成员角色（管理员和成员）、退出、移除和解散家庭都走通。

**做法**：接口服务先打底子（公共的小工具、审计的五个动作、限流的新阈值），再按依赖的方向从里往外做：`family` 的领域模型和四张表 → `ledger` 的角色解析和家庭账本 → `bookkeeping` 的成员档案列和清数据 → 家庭、成员档案、邀请的应用服务和接口 → 交易带成员档案 → F-003 留下的两个服务端改动。前端先改外壳（导航、账本的切换器、回退的提示、地址栏的参数、首页的类型），再做家庭页、加入页、交易页面的成员。最后端到端、文档和收尾。每个任务结束时两个代码库的检查都是通过的。

**技术栈**：不变（Java 21、Spring Boot 4.1.4、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、Ant Design 6.7.5、Vitest、Playwright）。前端新增一个依赖：`qrcode.react` 4.2.0（邀请的二维码在前端生成，ISC 许可，支持 React 19；决策 14）。服务端不引新的依赖。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)，下文用“FAM-I05”“INV-I12”“PROF-I03”“TXM-I04”“PER-I09”“WEB-U21”“E2E-18”“MAN-26”这样的编号指它们；F-003 留下的三个改动的用例用“F3-”开头（F3-U01、F3-U02、F3-I01、F3-U03）。

## 1. 全局约束

每个任务的要求都包含这一节。[F-001 的计划](../../F-001-sign-in-and-ledger/plan/README.md)第 1 节、[F-002 的计划](../../F-002-accounts-and-entries/plan/README.md)第 1 节和 [F-003 的计划](../../F-003-categories-and-search/plan/README.md)第 1 节里仍然有效的约束（分支与提交、提交之前的检查、分层、命名、时间、“今天”、数据库、测试、前端、本机的硬约束；金额、账本的隔离、并发、幂等、已删除的交易、新实体和迁移在同一个任务里提交；分类的行锁；批量更新；流水的查找；接口边缘；地址栏的参数；服务端组件和客户端组件的边界）照抄适用，执行每个任务前先读那三节。下面只写 F-004 新增或不同的地方。

**分支与提交**：两个代码库都在分支 `feature/f-004-family` 上做；脚注写 `Refs: #16` 和 `Feature: F-004`。

**术语**：家庭是 `Family`，成员关系是 `FamilyMembership`，邀请是 `Invitation`，成员档案是 `MemberProfile`，都放 `family/domain`。错误码的枚举叫 `FamilyErrorCode`，放 `family/domain/exception`，取值用 `ACC_` 开头（接口设计 5.3 节的模块码：家庭在功能规格的模块 01；决策 18），异常类照 `CategoryException` 的写法；`bookkeeping` 的 `TransactionErrorCode` 加一个 `TXN_MEMBER_PROFILE_NOT_USABLE`。

**模块依赖的方向**（设计 1.1、1.4、1.9 节；`ArchitectureRules` 强制，新模块自动适用两条模块规则）：

- `ledger` 里定义查询的端口 `FamilyMembershipQuery`，`family.application` 里的 `FamilyMembershipQueryImpl` 实现它；`ledger` 不依赖 `family`。
- `bookkeeping` 只通过 `family.application` 的 `MemberProfileAccess` 问档案；`family` 调 `bookkeeping.application` 的 `LedgerDataPurgeService`；`family` 只用 `ledger.application`、`bookkeeping.application`、`account.application` 里公开的东西。
- `shared` 不依赖任何模块。别的模块引用不了 `family` 的 `api`、`domain`、`infrastructure`。
- Spring 的 bean 之间不能有构造注入的环。写每个应用服务之前先画出它依赖的 bean，核一遍：`TransactionService` → `MemberProfileAccess` →（仓储、`LedgerService`）→ `LedgerAccessService` → `FamilyMembershipQueryImpl` →（只依赖仓储，不依赖任何应用服务）。

**家庭的行锁**（决策 01；设计 1.7 节）：凡是写家庭的（成员关系、邀请、档案、解散），先锁家庭的行（`FamilyRepository.findForUpdate`），锁完再读聚合、再检查、再改。锁的次序固定：家庭的行在前，之后才是成员档案、账本的数据；记账时账户、分类的行锁照旧，不在这里加家庭的锁。

**邀请的两步保存**（设计 1.2 节）：Hibernate 刷出去的次序是先插入、后更新。重新生成邀请时先作废旧邀请并 `saveAndFlush`，再加新的，否则会撞 `ux_invitations_family_active`。实现的人先写一个测试证明这一点（INV-I05），再把做法写下来。

**BR-01 的兜底**（决策 03）：应用服务先查“这个人有没有状态正常的成员关系”，数据库的带条件的唯一索引 `ux_family_memberships_active_user` 兜底。撞了唯一索引要翻译成 `ACC_ALREADY_IN_FAMILY`（422），翻译的写法照 `AccountService` 处理 `ACT_NAME_DUPLICATE` 的做法——注意事务的边界，不在同一个事务里捕获另一个事务方法抛出的异常。

**403 和 404**（设计 2.1、2.7 节）：家庭的接口用“当前用户的家庭”指代，路径里没有家庭的标识。没有状态正常的成员关系是 404；成员（不是管理员）调管理的接口是 403；路径里的成员关系、档案不在这个家庭时是 404，不区分“不存在”和“在别的家庭”。账本下的接口照旧：账本不存在、没有角色、角色不够都是 403。

**接口边缘**（设计 2.4、2.5 节）：`ACC_` 开头的错误码和 `TXN_MEMBER_PROFILE_NOT_USABLE` 一律 422；参数校验照旧是 `VALIDATION_FAILED` 加明细（`field`、`code`）；个人账本里带了成员档案、转账里带了成员档案是 `UNEXPECTED`；家庭账本里记账时本人没有绑定的档案是 `REQUIRED`；`accept` 的 `profileId` 和 `newProfile` 都没带或都带了是 `VALIDATION_FAILED`。请求对象里可选的布尔用包装的 `Boolean`（F-003 遗留第 3 条：Jackson 3 对基本类型的字段遇到 `null` 会报 400）。

**写死清单的测试**：加一类东西之前先找写死清单的测试——`SchemaMatchesDesignMigrationTest`（`BUSINESS_TABLES`、`TABLE_LIST`、`EXPECTED_FOREIGN_KEYS`、`src/test/resources/schema/expected-columns.csv`、`expected-indexes.csv`、注释里的“十三张”）、`OpenApiContractTest`（端点清单 33 个，`@DisplayName` 里的数量）、`TransactionsMigrationTest`（写死的“迁移 1 到 10”）、`ArchitectureRules`。

**接口文档和契约清单**：每加完一组接口就重新导出 `services/api/openapi.json`、更新 `OpenApiContractTest` 的端点清单，不等到收尾（F-003 执行时的调整：不这样做，中间任务的全量检查一直是红的）。前端的 `types.gen.ts` 每个用到新类型的前端任务自己跑 `pnpm gen:api`。

**地址栏的参数**（设计 4.7 节）：流水页多一个可重复的参数 `member`，读法照旧只在 `src/lib/query-params.ts` 一处；交给接口的是 `memberProfileId`。两个日期都清空、又没勾“全部日期”时按全部日期算（决策 17）。

**服务端组件和客户端组件的边界**：F-003 计划第 1 节的那条照旧。家庭页里被服务端页面直接引用、用了 antd 的组件逐个判断要不要标 `"use client"`；`family-avatars.tsx` 照 `category-icons.tsx` 的限制（只从客户端的模块树引入）。每个前端任务收尾时在真实运行的应用里把新页面打开一遍（有数据的和没数据的各一次）。

**端到端的注册预算**（决策 16）：新的 `family.spec.ts` 是一个串行分组，`beforeAll` 经接口注册两个人，三条用例共用；分组每跑一遍 `beforeAll` 就注册 2 次，失败后整组重跑时再注册一遍。PR 冒烟 8 次变 10 次（带重试最坏 13 变 17）；合并后的全量 11 次变 13 次，带重试最坏 19 变 29——预算按两个串行分组（`categories-and-search.spec.ts`、`family.spec.ts`）统一算，三条用例先后各失败一次时分组最多各跑四遍，分别多 3 次和 6 次。29 超过现在调到的 20，所以把持续集成里注册限流的阈值从 20 调到 30，`ci.yml`、`playwright.config.ts`、各 spec 文件头里算预算的注释一起改。分组整组重跑时 `beforeAll` 再注册一遍，由 Task 17 的一次故意失败的运行实证。

**时间**：时间戳一律从 `Clock` 取（本机是截到微秒的 `MicrosecondClock`，持续集成的 Linux 带纳秒）；新写的测试里不出现 `Instant.now()`、`LocalDate.now()`、`System.currentTimeMillis()`，收尾时搜一遍。集成测试里涉及限流的用例，用例之间用 `TestClock.advance` 拨过一个窗口。

**不动的东西**：`currency`、`sample` 的主代码不动。F-001 到 F-003 已有的行为不变，除了需求写明的几处：账本列表多一个字段和家庭账本、交易的相关接口多字段和参数、首页的账本类型多一种，以及 F-003 留下的三个改动（决策 17）。

## 2. 重点关注

规格隐含、但容易漏测的情形。每一项都挂到了负责它的任务上。

1. 重新生成邀请时不撞 `ux_invitations_family_active`：先作废并刷出去，再加新的。INV-I04、INV-I05，Task 8。
2. 两个人同时创建家庭、同时接受邀请：应用服务先查、唯一索引兜底，撞了是 422 不是 500；翻译时不把事务标成只能回滚。FAM-I11，Task 5；INV-I32，Task 8。
3. 同一个邀请码两个人同时用；一个人同时接受两家的邀请。INV-I31、INV-I32，Task 8。
4. 两个管理员请求交错转让：状态正常的成员里管理员始终恰好一位。FAM-I38，Task 6。
5. 解散时按外键要求的次序物理删除，已删除还没清除的流水一并删；解散之后账本是已删除的，成员关系都已结束。FAM-I41，Task 6；FAM-D16、TXM-I21，Task 4。
6. 家庭账本的权限经端口问 `family`；状态不是正常的账本一律没有权限；`OWNER` 不用于家庭账本；只读的一列映射保留。PER-U01 到 PER-U04、PER-U07，Task 3。
7. 账本列表的回退：`remembered` 只读记下的账本，`current` 才回退；`fellBackToPersonal` 只在记下的账本访问不了时为真。PER-U05，Task 3；PER-I09，Task 5。
8. 交易的成员档案：个人账本不能带，家庭账本里必须带（没带用本人绑定的）；编辑一笔档案已归档的流水、带的还是原来那个时放行。TXM-I03、TXM-I04、TXM-I09，Task 9。
9. 记账默认值的账户和分类本来就按记账人过滤：只加 `memberProfileId`，不改别的。TXM-I12、TXM-I13，Task 9。
10. 删除档案之前核对“名下有没有交易”，含已删除还没清除的。FAM-D16 里的 `memberProfileInUse`，Task 4；PROF-I18，Task 7。
11. 审计日志的约束：已合并的迁移不能改，用 `V0015` 放宽。FAM-D12，Task 1。
12. 查看和接受邀请共用一个限流器，每个地址每分钟 10 次；集成测试里每条用例单独的客户端地址。INV-I33、INV-I34，Task 1、Task 8。
13. 家庭页的新组件逐个核服务端和客户端的边界；单元测试和构建照不到，要在真实运行的应用里打开。WEB-U08、WEB-U09，Task 13、Task 14。
14. 端到端的注册预算：全量带重试最坏 29 次超过 20，持续集成调到 30；先用一次故意失败的运行数一数。E2E-18 到 E2E-20，Task 17。
15. F-003 留下的三个改动：标签的拼音序、父分类须是正常的、两个日期都清空按全部日期。F3-U01、F3-U02、F3-I01，Task 10；F3-U03，Task 12。
16. 生成邀请的管理员不再是管理员时邀请失效（转让的时候作废）；成员自己退出不作废邀请。INV-I36，Task 8；FAM-I29，Task 5。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | 底子：公共的小工具、审计的五个动作、限流的阈值、按标识读用户 | `services/api` | `feature/f-004-family` | 助手 | 未开始 |
| 2 | `family` 的领域模型、仓储和四张表 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | `ledger`：家庭账本的角色、创建、列表和回退 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | `bookkeeping`：交易的成员档案列和按账本清数据 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 家庭的应用服务和接口（上）：创建、当前、修改、成员列表、移除、退出 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 家庭的应用服务和接口（下）：转让、解散 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 成员档案的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 邀请：生成、查看、校验、接受 | `services/api` | 同上 | 助手 | 未开始 |
| 9 | 交易带成员档案：规则、请求响应、查找、默认值 | `services/api` | 同上 | 助手 | 未开始 |
| 10 | F-003 留下的两个服务端改动和一个注释 | `services/api` | 同上 | 助手 | 未开始 |
| 11 | 接口服务的收尾：登录状态、跨站、契约清单、全量检查 | `services/api` | 同上 | 助手 | 未开始 |
| 12 | 前端的外壳：导航、切换器、回退的提示、地址栏的参数 | `apps/web` | 同上 | 助手 | 未开始 |
| 13 | 家庭页（没有家庭时）和创建、编辑家庭 | `apps/web` | 同上 | 助手 | 未开始 |
| 14 | 家庭页（有家庭时）：成员、邀请、成员档案、退出与解散 | `apps/web` | 同上 | 助手 | 未开始 |
| 15 | 加入页；登录和注册带着回到加入页 | `apps/web` | 同上 | 助手 | 未开始 |
| 16 | 交易页面的成员：记账、编辑、详情、列表、筛选 | `apps/web` | 同上 | 助手 | 未开始 |
| 17 | 端到端用例；持续集成的注册限流调到 30 | `apps/web` | 同上 | 助手 | 未开始 |
| 18 | 文档同步 | 文档 | 同上 | 助手 | 未开始 |
| 19 | 收尾：整条分支的评审、执行记录、测试与验收、PR | 全部 | 同上 | 助手 | 未开始 |

下面的路径省略前缀：接口服务是 `services/api/src/main/java/io/github/cwowhappy/familyfinance/`（测试把 `main` 换成 `test`），前端是 `apps/web/src/`。接口服务的验证命令里，`check` 之前先导出 Docker 的两个环境变量（值在 F-001 计划第 1 节）；同一个工作树里同一时间只跑一个 Gradle 进程；看结果写进文件再看，不用管道。

## 4. 接口服务

### Task 1：底子：公共的小工具、审计的五个动作、限流的阈值、按标识读用户

- **改哪些文件**：
  - 新建 `shared/domain/BusinessDates.java`（把 `bookkeeping` 里 `LedgerDates` 的时区和“今天”挪过来）、`shared/api/ClientRequests.java`（把 `account/api/ClientRequests.java` 挪过来、改成公开的）、`shared/application/ClientInfo.java`（`ClientRequests.of` 返回的类型，必须一起挪，否则共享内核就依赖了 `account` 模块）；修改 `bookkeeping/domain/LedgerDates.java`（只留转发，调用方不改）、`account/api/` 里引用 `ClientRequests` 的地方（控制器和 `SessionController`）、`account` 里引用 `ClientInfo` 的七个类（`AuthController`、`UserController`、`SessionService`、`UserService`、`PasswordService`、`AuthService`、`AuditLogService`——以 grep 的结果为准）
  - 修改 `account/domain/AuditAction.java`（加五个取值）、`account/application/AuditLogService.java`（加五个方法，一一对应，对象是家庭的标识）
  - 新建 `src/main/resources/db/migration/V0015__widen_audit_actions.sql`；修改 `account/infrastructure/ratelimit/RateLimitProperties.java`（`joinPerMinute`）、`src/main/resources/application.yml`（`app.security.rate-limit.join-per-minute: 10`——这个属性类是构造绑定的 record，配置文件里不写就没有值）、`RateLimitFilter.java`（加两条路径 `POST /api/v1/invitations/accept`、`POST /api/v1/invitations/check`，共用一个限流器——决策 13）、`AccountConfig` 里装配限流的地方（环境变量 `APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE`）
  - 修改 `account/application/UserService.java`（加 `List<UserResponse> listByIds(Collection<UUID> userIds)`）
  - 修改 `deploy/compose.yaml`（照注册限流的那一行把 `APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE` 传给接口服务，默认 10）
  - 测试：`AuditLogServiceTest`（或现在的审计测试）、`RateLimitFilterTest`、新建 `account/AuditActionsMigrationTest.java`（照 `TagsMigrationTest` 的写法）、`shared/` 下 `BusinessDates` 的测试（从 `LedgerDates` 的测试挪过来或转测）
- **用到的接口**：`LedgerDates` 现有的方法、`AuditLogService` 现有方法的签名和事务的边界、`RateLimitProperties` 的装配方式。
- **产出的接口**：签名照设计 1.6 节。
- **要写的测试**：FAM-D12（前十条审计动作写得进去、别的不行）；`RateLimitFilterTest` 加两条（两条新路径都按新的阈值计数；共用一个计数：一条路径用掉 6 次、另一条用掉 4 次之后，第 11 次是 429 并带 `Retry-After`）；审计的五个方法各一条单元用例（记下的动作、对象、结果）。
- **怎么验证**：`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 不受影响：`V0015` 不动表和列；新的 CHECK 由 `AuditActionsMigrationTest` 验）。
- **步骤**：
  - [ ] 写 `AuditActionsMigrationTest` 和限流的用例，跑，确认失败
  - [ ] 挪两个小工具；加审计动作、迁移、限流、`listByIds`
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上家庭功能要用的审计动作、限流阈值和公共小工具`

### Task 2：`family` 的领域模型、仓储和四张表

- **改哪些文件**：
  - 新建 `family/domain/` 下的 `Family.java`、`FamilyMembership.java`、`Invitation.java`、`MemberProfile.java`，枚举 `FamilyStatus`、`FamilyRole`、`MembershipStatus`、`JoinMethod`、`LeaveReason`、`InvitationStatus`、`Relationship`、`ProfileStatus`，只读视图 `ActiveMembershipView`，仓储接口 `FamilyRepository.java`、`MemberProfileRepository.java`，`exception/FamilyErrorCode.java`、`exception/FamilyException.java`
  - 新建 `family/infrastructure/persistence/` 下的 `JpaFamilies.java`、`JpaFamilyMemberships.java`、`JpaInvitations.java`、`JpaMemberProfiles.java`、`FamilyRepositoryImpl.java`、`MemberProfileRepositoryImpl.java`
  - 新建 `src/main/resources/db/migration/V0013__create_families.sql`（四张表、索引、约束，给 `ledgers.family_id` 补外键；文件开头的注释照 `V0010`；DDL 照设计 3.2 节）
  - 修改 `schema/SchemaMatchesDesignMigrationTest.java`（`BUSINESS_TABLES`、`TABLE_LIST`、`EXPECTED_FOREIGN_KEYS`、注释里的张数）、`src/test/resources/schema/expected-columns.csv`、`expected-indexes.csv`；`ddl-auto: validate` 下实体的列要和迁移一致
  - 测试：新建 `family/domain/` 下的 `FamilyTest`、`MemberProfileTest`；`family/infrastructure/persistence/` 下的 `FamiliesMigrationTest`（照 `LedgersMigrationTest`、`TagsMigrationTest`；迁移的条数按目录里的文件数核对，Task 4 之后再收紧到 15）、`FamilyConstraintsTest`、`FamilyLockingTest`（照 `AccountLockingTest`）
- **用到的接口**：现有的聚合和仓储的写法（`Tag`、`Ledger`、`CategoryRepositoryImpl`）、`UuidV7Generator`、`MicrosecondClock`、`BusinessDates`（Task 1）。
- **产出的接口**：聚合的方法、仓储的方法照设计 1.2、1.3 节的表；列、索引、约束的名字照 3.2 节的 DDL。
- **要写的测试**：FAM-U01 到 FAM-U23（领域规则，纯单元，不启动框架；`Family.create` 的名称规则、状态的变化、每条断言抛的错）；FAM-D01（这个任务的迁移在空库上能执行）、FAM-D02 到 FAM-D10、FAM-D14、FAM-D15（每条约束用一个违反它的插入来验；`findForUpdate` 确实在等锁）。FAM-D11、FAM-D13 在 Task 4，FAM-D12 在 Task 1。出生日期的“今天”由应用服务传进来（`today`），聚合的单元测试传固定的日期。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.family.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 认四张新表和外键；领域层的分支覆盖率不低于 90%；`ArchitectureRules` 两条模块规则对 `family` 通过——领域层不依赖 Spring、Jackson、Hibernate）。
- **步骤**：
  - [ ] 写 `FamiliesMigrationTest`、`FamilyConstraintsTest` 和领域的单元测试，跑，确认失败
  - [ ] 写迁移；写聚合、枚举、仓储接口和实现
  - [ ] 更新写死清单的测试
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 新增家庭的领域模型、四张表和仓储`

### Task 3：`ledger`：家庭账本的角色、创建、列表和回退

- **改哪些文件**：
  - 新建 `ledger/application/FamilyMembershipQuery.java`、`ActiveFamilyMembership.java`、`FamilyRoleView.java`（端口，签名照设计 1.4 节的代码块）
  - 新建 `family/application/FamilyMembershipQueryImpl.java`（只依赖 `FamilyRepository`，避免 bean 的环）
  - 修改 `ledger/application/LedgerAccessService.java`（`roleIn` 问端口，并改成包内可见；`allows` 加“状态不是正常的一律没有权限”）、`ledger/domain/Ledger.java`（`createFamily`、`delete`）、`ledger/domain/LedgerRole.java`（`OWNER` 的注释）、`ledger/application/LedgerService.java`（`createFamilyLedger`、`findFamilyLedger`、`listAccessibleLedgers`、`markDeleted`）、`LedgerSelectionService.java`（`remembered`）、`application/dto/LedgerResponse.java`（`familyId`）、`LedgerListResponse.java`（`fellBackToPersonal`）、`ledger/api/LedgerController.java`（`list` 装新的响应）
  - 修改 `services/api/openapi.json`（重新导出）、`shared/api/OpenApiContractTest.java`（端点数不变，响应的字段变了）
  - 测试：修改 `ledger/application/LedgerAccessServiceTest.java`、`LedgerSelectionServiceTest.java`、`ledger/LedgerEndpointsIntegrationTest.java`；新建 `support/TestFamilies.java`（测试的夹具：用仓储直接建家庭、成员关系、档案和家庭账本，返回标识；Task 5 补上“加成员”，Task 8 之前的集成测试都靠它造成员关系）
- **用到的接口**：`Ledger.createPersonal` 的写法（`createFamily` 照它）、`CategorySetupService.copyPresetCategories`、`LedgerSelectionRepository`。
- **产出的接口**：

```java
// ledger.application
public interface FamilyMembershipQuery {
  Optional<ActiveFamilyMembership> activeMembershipOf(UUID userId);
}
public record ActiveFamilyMembership(UUID familyId, FamilyRoleView role) {}

// LedgerService 新增
LedgerResponse createFamilyLedger(UUID familyId, String name, UUID createdBy, Instant now);
Optional<LedgerResponse> findFamilyLedger(UUID familyId);
List<LedgerResponse> listAccessibleLedgers(UUID userId);
void markDeleted(UUID ledgerId, Instant now);

// LedgerSelectionService 新增：只读出记下的账本，不做回退
Optional<UUID> remembered(UUID userId);
```

- **要写的测试**：FAM-U24、FAM-U25（`Ledger.createFamily` 的类型、归属和默认值；`delete` 的状态变化）；PER-U01 到 PER-U07（角色解析、状态不是正常、只读的映射、个人账本不变、`remembered` 和 `current` 的区别、账本列表的排序、家庭账本上解析不出 `OWNER`）；PER-I05 到 PER-I08（账本列表、详情、切换当前账本、没有家庭的人选不了家庭账本——用夹具建的成员关系）；`LedgerEndpointsIntegrationTest` 里现有用例都过。
- **怎么验证**：`./gradlew test --tests '*ledger*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过；`git diff services/api/openapi.json` 里只有 `LedgerResponse` 的 `familyId` 和 `LedgerListResponse` 的 `fellBackToPersonal`。
- **步骤**：
  - [ ] 写 PER-U01 到 PER-U07 和夹具，跑，确认失败
  - [ ] 加端口和实现；改 `LedgerAccessService`、`Ledger`、`LedgerService`、`LedgerSelectionService`、两个响应、控制器
  - [ ] 重新导出 `openapi.json`，核 diff
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 让账本的权限认家庭成员的角色并加上家庭账本的创建和列表`

### Task 4：`bookkeeping`：交易的成员档案列和按账本清数据

- **改哪些文件**：
  - 修改 `bookkeeping/domain/Transaction.java`（`memberProfileId`；`record`、`transfer`、`change` 各加一个参数，原样保存）、`bookkeeping/domain/TransactionRepository.java`（`existsByMemberProfile`、`deleteAllByLedgerId`）、`infrastructure/persistence/TransactionRepositoryImpl.java`、`JpaTransactions.java`；`AccountRepository`、`CategoryRepository`、`TagRepository` 和各自的实现各加 `deleteAllByLedgerId`（批量删除，照 `recategorize` 的写法）
  - 新建 `src/main/resources/db/migration/V0014__add_member_profile_to_transactions.sql`
  - 新建 `bookkeeping/application/LedgerDataPurgeService.java`（只依赖本模块的仓储）
  - 修改 `bookkeeping/TransactionsMigrationTest.java`（写死的“迁移 1 到 10”改成按目录里的迁移数核对）、`TransactionService.java` 里调 `record`、`transfer`、`change` 的地方（新参数先传空），以及测试里这三个工厂的其余调用处（`TransactionsBulkUpdateTest`、`TransactionSearchIntegrationTest`、`AccountEndpointsIntegrationTest`、`TransactionServiceTest`、`TransactionPolicyDomainServiceTest`、`support/TestAccounts` 等约十个文件，以 grep 为准），`SchemaMatchesDesignMigrationTest.java`、`expected-columns.csv`、`expected-indexes.csv`（`openapi.json` 这一步不变：请求和响应的字段到 Task 9 才加）
  - 测试：修改 `bookkeeping/domain/TransactionTest.java`（三个工厂带成员档案）、`TransactionsMigrationTest`；新建 `bookkeeping/infrastructure/persistence/LedgerDataPurgeIntegrationTest.java`
- **用到的接口**：`Transaction` 三个工厂现在的参数表、`recategorize` 的批量更新写法。
- **产出的接口**：

```java
// bookkeeping.application（应用服务的类，和应用层其他服务一样，不拆接口和实现）
public class LedgerDataPurgeService {
  /** 删除一个账本下的全部数据：交易（含已删除还没清除的）、账户、分类、标签。按外键要求的次序。返回删除的交易数。 */
  int purge(UUID ledgerId);
  /** 名下有没有交易引用这个成员档案，含已删除还没清除的。 */
  boolean memberProfileInUse(UUID memberProfileId);
}
```

- **要写的测试**：FAM-U26（三个工厂原样保存成员档案，聚合不判空）；FAM-D11（`member_profile_id` 可空、在外键之后）；FAM-D13（`fk_transactions_member_profile`）；FAM-D16、TXM-I21（`purge` 按次序删干净，别的账本不动；`memberProfileInUse` 对已删除未清除的也为真）；FAM-D01 在这里收紧（三个迁移都在了，一共 15 条）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写迁移测试和 `LedgerDataPurgeIntegrationTest`，跑，确认失败
  - [ ] 写迁移；改聚合和仓储；写 `LedgerDataPurgeService`
  - [ ] 改三个工厂的调用处、`TransactionsMigrationTest` 和写死清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上交易的成员档案列和按账本清数据的服务`

### Task 5：家庭的应用服务和接口（上）：创建、当前、修改、成员列表、移除、退出

- **改哪些文件**：
  - 新建 `family/application/FamilyService.java`（本任务写 `create`、`current`、`update`、`listMemberships`、`removeMember`、`leave`；`transferAdmin`、`dissolve` 在 Task 6）、`family/application/dto/` 下的 `CreateFamilyRequest`、`UpdateFamilyRequest`、`FamilyResponse`、`MembershipResponse`（`TransferAdminRequest`、`DissolveFamilyRequest` 在 Task 6，`InvitationResponse` 在 Task 8）、`family/api/FamilyController.java`（本任务 6 个端点：创建、当前、修改、成员列表、移除、退出）
  - 修改 `config/DomainConfig.java`（如果需要）、`services/api/openapi.json`、`shared/api/OpenApiContractTest.java`（33 加 6）
  - 测试：新建 `family/FamilyEndpointsIntegrationTest.java`、`family/FamilyCreateConcurrencyIntegrationTest.java`（FAM-I11，照 `RegistrationIntegrationTest` 里 ACC-I58 的并发写法）、切片的参数校验测试；`support/TestFamilies.java` 补上“加成员、加档案”（邀请的接口在 Task 8 才有，那之前造邀请也用仓储）
- **用到的接口**：`FamilyRepository` 的方法（`findForUpdate`、`existsActiveMembershipOf` 等）、`MemberProfileRepository`、`LedgerService.createFamilyLedger`、`LedgerSelectionService.select`、`AuditLogService` 的“移除成员”、`UserService.get`（创建人的昵称）和 `listByIds`、`shared.api.ClientRequests.of`、`BusinessDates`（档案的 `today`）。创建人的档案直接用聚合建（设计 1.2 节的编排），不经 `MemberProfileService`（它在 Task 7）。
- **产出的接口**：接口照设计 2.1 节的表的前 6 行（创建、当前、修改、成员列表、移除成员、退出）；编排照 1.2 节 `FamilyService` 的表。
- **要写的测试**：FAM-I01 到 FAM-I16（创建、当前）、FAM-I17 到 FAM-I19（修改）、FAM-I20 到 FAM-I27（成员列表、移除）、FAM-I28 到 FAM-I32（退出）；FAM-I14 的第一段（没有家庭的用户对本任务已有的 5 个 `/families/current/…` 接口都是 404；创建家庭的 `POST /families` 对他是 201，不在这条用例里）；PER-I04（账本列表里的家庭账本）、PER-I09（被移除之后账本列表的回退标志）、PER-I10（成员在家庭账本里能管账户、分类、标签——这些接口 F-002、F-003 就有，用夹具建好的家庭验）、PER-I12 到 PER-I14（隔离）；PER-I15、PER-I16 里本任务已有的接口（`GET /families/current`、成员列表、账本列表），其余的接口在后面的任务里补。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.family.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（端点清单 39 个）；`git diff services/api/openapi.json` 里只有家庭的新端点和响应。
- **步骤**：
  - [ ] 写集成的测试（先写正常的路径，再逐个错误码，每写一批跑一批）和 FAM-I11 的并发用例，跑，确认失败（端点不存在是 404）
  - [ ] 写 `FamilyService` 的六个方法（每个公开方法第一行是权限判定，写的先锁家庭的行）和控制器；`create` 在调 `select` 之前先 `saveAndFlush`（设计 1.2 节）
  - [ ] 重新导出 `openapi.json`，更新端点清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上家庭的创建、修改、成员列表、移除和退出接口`

### Task 6：家庭的应用服务和接口（下）：转让、解散

- **改哪些文件**：修改 `family/application/FamilyService.java`（加 `transferAdmin`、`dissolve`）、`family/api/FamilyController.java`（加转让、解散两个端点）；新建 `family/application/dto/TransferAdminRequest.java`、`DissolveFamilyRequest.java`；修改 `services/api/openapi.json`、`shared/api/OpenApiContractTest.java`（39 加 2）；测试：`family/FamilyEndpointsIntegrationTest.java` 补用例，新建 `family/FamilyTransferConcurrencyIntegrationTest.java`（FAM-I38，照 `CategoryWriteEndpointsIntegrationTest` 的并发写法）。
- **用到的接口**：`FamilyRepository.findForUpdate`、`LedgerService.findFamilyLedger`、`markDeleted`、`LedgerDataPurgeService.purge`、`MemberProfileRepository.deleteByFamilyId`、`AuditLogService` 的“转让管理员”“解散家庭”。
- **产出的接口**：接口照设计 2.1 节的表里转让、解散两行；编排照 1.2 节。
- **要写的测试**：FAM-I33 到 FAM-I38（转让，含并发的 FAM-I38：恰好一个 200、另一个 403）、FAM-I39 到 FAM-I45（解散，含解散之后账本下的接口都是 403 的 FAM-I45）；FAM-I14 的第二段（转让、解散两个接口）；PER-I11（转让之后权限互换）。
- **怎么验证**：同 Task 5（端点清单 41 个）。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 写两个方法（转让之后作废有效邀请——需求 12，聚合里做；解散按设计 3.3 节的次序删）和两个端点
  - [ ] 重新导出 `openapi.json`，更新端点清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上家庭的转让管理员和解散接口`

### Task 7：成员档案的应用服务和接口

- **改哪些文件**：新建 `family/application/MemberProfileService.java`、`family/api/MemberProfileController.java`、`family/application/dto/` 下的 `MemberProfileRequest`、`NewMemberProfileRequest`（加入时新建档案用，Task 8 用）、`MemberProfileResponse`；修改 `services/api/openapi.json`、`shared/api/OpenApiContractTest.java`（41 加 6）；测试：新建 `family/MemberProfileEndpointsIntegrationTest.java`、切片的参数校验测试。
- **用到的接口**：`FamilyRepository.findForUpdate`、`MemberProfileRepository` 的方法、`LedgerDataPurgeService.memberProfileInUse`、`UserService.listByIds`、`BusinessDates`（`today`）。
- **产出的接口**：接口照设计 2.3 节；编排照 1.3 节。
- **要写的测试**：PROF-I01 到 PROF-I21、PROF-I23（PROF-I22 要接受邀请的接口，在 Task 8；PROF-I13 在这里只断言状态和库里的 `member_profile_id`，响应里的 `memberProfileName` 到 Task 9 补）；FAM-I14 的第三段（成员档案的 6 个接口）；PER-I15、PER-I16 里成员档案的接口（`GET …/member-profiles`、`PUT …/member-profiles/{李四}`）。
- **怎么验证**：同 Task 5（端点清单 47 个）。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 写应用服务和控制器
  - [ ] 重新导出 `openapi.json`，更新端点清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上成员档案的管理接口`

### Task 8：邀请：生成、查看、校验、接受

- **改哪些文件**：新建 `family/domain/service/InvitationCodeGenerator.java`（`SecureRandom`，32 个字符；在 `DomainConfig` 装配）、`family/application/InvitationService.java`、`family/api/InvitationController.java`（`check`、`accept`）、`family/application/dto/` 下的 `InvitationCodeRequest`、`InvitationAcceptRequest`、`InvitationCheckResponse`、`InvitationAcceptResponse`、`InvitationResponse`；修改 `family/api/FamilyController.java`（加生成邀请、查看有效邀请两个端点）、`config/DomainConfig.java`、`services/api/openapi.json`、`shared/api/OpenApiContractTest.java`（47 加 4）；测试：新建 `family/InvitationCodeGeneratorTest.java`、`family/InvitationEndpointsIntegrationTest.java`、`family/InvitationConcurrencyIntegrationTest.java`，切片的参数校验测试；INV-I08 换生成器的 `@TestConfiguration` 照 `TestClockConfig`。
- **用到的接口**：`Family.issueInvitation`、`acceptInvitation`、仓储的 `findByInvitationCode`、`invitationCodeExists`、`saveAndFlush`、`existsActiveMembershipOf`、`MemberProfileService` 的 `create`（或直接用聚合）、`RateLimitFilter`（Task 1 加的两条路径：`check` 和 `accept` 共用一个限流器）、`AuditLogService` 的“生成邀请”“成员加入”、`LedgerSelectionService.select`。
- **产出的接口**：接口照设计 2.1 节（邀请的两个）和 2.2 节；编排照 1.2 节 `InvitationService` 的表；邀请码的规范化只有一处（去首尾空白、转大写、去掉中间的连字符和空格），之后不是 8 位或字符不对是 `ACC_INVITATION_INVALID`。
- **要写的测试**：INV-U01、INV-U02；INV-I01 到 INV-I36（两步保存的 INV-I04、INV-I05；并发的 INV-I31、INV-I32；限流的 INV-I33、INV-I34——每条用例单独的客户端地址；审计的 INV-I35；转让之后失效的 INV-I36）；PROF-I22（退出后重新加入、绑定原来的档案）；FAM-I14 的第四段（邀请的两个接口）；PER-I15 里 `GET …/invitations/active` 的那一步。
- **怎么验证**：同 Task 5（端点清单 51 个）。
- **步骤**：
  - [ ] 写 `InvitationCodeGeneratorTest` 和两步保存的测试（INV-I05），跑，确认失败
  - [ ] 先用一个“作废和新增放在同一步”的写法跑 INV-I05，确认它撞 `ux_invitations_family_active`（证明设计 1.2 节的说法），把样本和结果写进任务的报告
  - [ ] 改成两步保存；写 `InvitationService`、控制器；`accept` 在调 `select` 之前先 `saveAndFlush`（设计 1.2 节）
  - [ ] 重新导出 `openapi.json`，更新端点清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上邀请的生成、查看、校验和接受`

### Task 9：交易带成员档案：规则、请求响应、查找、默认值

- **改哪些文件**：新建 `family/application/MemberProfileAccess.java`（签名照设计 1.5 节的代码块）；修改 `bookkeeping/application/TransactionService.java`（`record`、`update`、`transfer`、`list`、`defaults` 里成员档案的规则）、`bookkeeping/api/TransactionController.java`（查询参数 `memberProfileId`）、`application/dto/` 下的 `RecordTransactionRequest.java`（`memberProfileId`，可空，不加 `@NotNull`）、`TransactionResponse.java`（两个字段）、`TransactionDefaultsResponse.java`（顶层 `memberProfileId`）、`bookkeeping/domain/TransactionFilter.java`（`memberProfileIds`）和设计 1.5 节说的跟着改的四处、`TransactionRepositoryImpl.conditions`（`member_profile_id in (…)`）、`services/api/openapi.json`、`shared/api/OpenApiContractTest.java`；测试：修改 `bookkeeping/TransactionEndpointsIntegrationTest.java`、`TransactionDefaultsIntegrationTest.java`、`TransactionSearchIntegrationTest.java`、`TransactionFilterTest`；新建 `family/TransactionMemberProfileIntegrationTest.java`（F-004 的 TXM 用例单独放，不动 F-002、F-003 的大文件）。
- **用到的接口**：`LedgerService.getLedger(ledgerId).type()`、`MemberProfileAccess`、`TransactionRepository` 的 `findLastRecorded`（已按记账人过滤，不改）。
- **产出的接口**：

```java
// family.application，给 bookkeeping 用的只读查询
public interface MemberProfileAccess {
  /** 这个用户在这个账本所属的家庭里绑定的档案；个人账本、不是成员或者没有绑定时为空。 */
  Optional<UUID> boundProfileId(UUID ledgerId, UUID userId);
  /** 档案能不能被这个账本的流水引用：属于账本所属的家庭，状态正常（allowArchived 为真时已归档的也算）。 */
  boolean isUsable(UUID ledgerId, UUID profileId, boolean allowArchived);
  /** 一批档案的姓名；空集合不发查询。 */
  Map<UUID, String> namesOf(Collection<UUID> profileIds);
}
```

- **要写的测试**：TXM-I01 到 TXM-I20（记账、转账、编辑的规则；默认值；列表、详情的成员；按成员筛选，含已归档的档案和已删除的流水；成员能改别人的流水；退出之后留下的流水）；PROF-I13 里响应的 `memberProfileName`；F-002、F-003 的交易用例都过（个人账本的成员为空）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*' --tests 'io.github.cwowhappy.familyfinance.family.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过；`git diff services/api/openapi.json` 里只有交易的几个接口多出的字段和参数。
- **步骤**：
  - [ ] 写 TXM 的测试，跑，确认失败
  - [ ] 写 `MemberProfileAccess`；改 `TransactionService`、请求响应、`TransactionFilter`、仓储的条件、控制器
  - [ ] 重新导出 `openapi.json`，核 diff
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 让家庭账本里的交易带上成员档案并支持按成员筛选`

### Task 10：F-003 留下的两个服务端改动和一个注释

决策 17 和设计第 6 章清单里《代码规范》的那两行已随技术设计确认（2026-12-28）。

- **改哪些文件**：修改 `bookkeeping/application/TagService.java`（`list` 按拼音序排：`java.text.Collator`，不引新的依赖）、`bookkeeping/domain/service/CategoryPolicyDomainService.java`（`checkParent` 加“父分类须是状态正常的分类”，不满足是 `CAT_PARENT_NOT_USABLE`）、`architecture/ArchitectureRules.java`（去掉“暂定、等用户确认”的注释——口径按《代码规范》3.5 第 5 条、3.6 第 2 条改完之后的说法）；测试：修改 `TagEndpointsIntegrationTest`、`CategoryPolicyDomainServiceTest`、`CategoryWriteEndpointsIntegrationTest`。
- **要写的测试**：F3-U01（标签列表的排序：拼音序，样本是 香蕉、苹果、菠菜——按码点序和按拼音序的次序不一样）；F3-U02、F3-I01（`checkParent` 对已隐藏的父分类抛 `CAT_PARENT_NOT_USABLE`：单元一行，接口上在已隐藏的分类下新增、挪入各一条）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写两个用例，跑，确认失败
  - [ ] 改 `TagService.list` 和 `checkParent`；去掉 `ArchitectureRules` 里暂定的注释
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`fix(api): 让标签按拼音排序并拒绝挂在已隐藏的分类下`

### Task 11：接口服务的收尾：登录状态、跨站、契约清单、全量检查

- **改哪些文件**：`shared/api/OpenApiContractTest.java`（端点清单 51 个，`@DisplayName` 里的数量）、`services/api/openapi.json`（最后再导一次，核 diff 只有 F-004 的东西）；新建 `family/FamilyAuthIntegrationTest.java`（表驱动：18 个接口各发一个没有登录的、一个必须先改密码状态下的请求；14 个写接口各发一个跨站的）。
- **要写的测试**：PER-I01、PER-I02、FAM-I03、PER-I03。
- **怎么验证**：`./gradlew cleanTest spotlessCheck check jacocoTestReport`，先导出 Docker 的两个环境变量；全部通过，领域层有分支的类每个不低于 90%（含 `family.domain`）；看结果文件的时间戳确认测试真的执行了；收尾时搜一遍新测试里的 `Instant.now()`。
- **步骤**：
  - [ ] 写表驱动的登录状态和跨站的用例，跑，确认通过（前面几个任务的单条用例已经在，这里是汇总；有不通过的回到对应的任务修）
  - [ ] 核契约清单；跑全量检查
  - [ ] 提交：`test(api): 覆盖家庭接口的登录状态、跨站和契约清单`

## 5. 前端

前端任务的验证命令：在 `apps/web` 里 `pnpm gen:api` 之后依次跑 `pnpm format`、`pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`，退出码都是 0。接口服务跑着的时候（本机的整套环境，起法照 F-002 的 Task 15），每个任务收尾前在真实运行的应用里把新页面或改过的页面打开一遍（有数据的和没数据的各一次）：单元测试照不到服务端组件和客户端组件的边界，构建也不预渲染动态路由。

### Task 12：前端的外壳：导航、切换器、回退的提示、地址栏的参数

- **改哪些文件**：
  - 修改 `proxy.ts`（`x-pathname` 写路径加查询串：现在只写路径，没登录的人打开 `/join?code=…` 登录之后回跳会丢掉 `code`）、`proxy.test.ts`（现有“请求头里有当前的路径”那条之外，加一条带查询串的）
  - 修改 `features/app-shell/components/AppShell.tsx`（导航多一项“家庭”，排在“分类与标签”之后；页头的切换器；回退的提示）、`AppShell.test.tsx`（“五个导航项”改成六个）；新建 `features/app-shell/components/LedgerSwitcher.tsx`（客户端组件：两项时是下拉，选中后调 `selectCurrentLedger` 再 `router.refresh()`；失败时提示、选中项退回）、`features/app-shell/components/LedgerFallbackNotice.tsx`（名字实现者定：盯着 `fellBackToPersonal` 从假变真，弹一次提示并把记住的账本改成个人账本）及各自的测试
  - 修改 `features/app-shell/test-fixtures.ts`（加 `aFamilyLedger`：类型是家庭账本的一项，照现有的 `aLedger`——切换器和首页的测试要用）
  - 修改 `app/(app)/layout.tsx`（把账本的列表——只取 `id`、`name`、`type`——和 `fellBackToPersonal` 交给外壳）、`layout.test.tsx`
  - 修改 `features/ledger/server-api.ts`（加 `currentLedger()`：账本列表里标成当前的那一项；个人账本和家庭账本靠它的 `type` 区分）、`features/ledger/components/LedgerOverview.tsx` 和它的测试（类型的中文名加“家庭账本”，后面带“全体成员可见”）
  - 修改 `features/transactions/search-params.ts` 和它的测试（地址栏多一个可重复的 `member`，交给接口的是 `memberProfileId`；`hasUserFilter` 认它）、`features/transactions/components/TransactionFilters.tsx` 和它的测试（两个日期都清空、又没勾“全部日期”时视同勾了：提交时把勾打上、地址写 `range=all`——决策 17 的第三件）
- **用到的接口**：`LedgerListResponse` 新增的 `fellBackToPersonal`、`LedgerResponse.familyId`（Task 3 之后 `pnpm gen:api` 生成）、`selectCurrentLedger`（`features/ledger/api.ts`）、`safeNextPath`（`lib/routing.ts`，这一步不用改）。
- **产出的接口**：

```ts
// features/ledger/server-api.ts
/** 当前账本那一项（类型是个人账本还是家庭账本，页面按它决定有没有“成员”）。取不到时抛错，同 currentLedgerId。 */
export async function currentLedger(): Promise<LedgerResponse>;

// features/transactions/search-params.ts：TransactionSearch 多一个成员条件
memberProfileIds: string[]; // 地址栏的参数名是 member，可重复
```

- **要写的测试**：WEB-U01（导航）、WEB-U30 到 WEB-U33（切换器、只有一项时、回退的提示——属性从假变真时弹一次，之后不再是真就不弹）、WEB-U41（地址栏的 `member`）、WEB-U42（首页的类型）、WEB-U45（`proxy.ts` 写进 `x-pathname` 的是路径加查询串）、F3-U03（两个日期都清空按全部日期算）；`search-params.test.ts`、`TransactionFilters.test.tsx`、`LedgerOverview.test.tsx`、`AppShell.test.tsx`、`layout.test.tsx` 里现有的用例都过。
- **怎么验证**：上面那串命令；在真实运行的应用里看页头（一个账本时和现在一样）。
- **步骤**：
  - [ ] 跑 `pnpm gen:api`，确认 `types.gen.ts` 里多了 `fellBackToPersonal` 和 `familyId`
  - [ ] 写测试，跑，确认失败
  - [ ] 改 `proxy.ts`、外壳、布局、`server-api`、首页、`search-params`、筛选栏
  - [ ] 跑同一个命令，确认通过；在真实运行的应用里打开首页和流水页
  - [ ] 提交：`feat(web): 加上导航的家庭项、账本的切换器和切回个人账本时的提示`

### Task 13：家庭页（没有家庭时）和创建、编辑家庭

- **改哪些文件**：新建 `app/(app)/family/page.tsx`（服务端组件：`requireUser` 之后取当前家庭；没有家庭的渲染两张卡片，有家庭的渲染 Task 14 的五块——这一步先留“有家庭”的空壳，只放家庭信息）、`features/family/server-api.ts`（`import "server-only"`；`getCurrentFamily()`——404 时返回空，不抛；`listMemberProfiles()` 同样）、`features/family/api.ts`（创建、修改、成员、邀请、档案的全部调用，照 `features/ledger/api.ts` 的写法）、`features/family/family-avatars.tsx`（照 `category-icons.tsx`，只能从客户端的模块树引入）、`features/family/test-fixtures.ts`（`aFamily`、`aMembership`、`anInvitation`——后面几个前端任务的测试都用）、`features/family/components/` 下的 `CreateFamilyForm.tsx`、`FamilyInfo.tsx`（家庭信息和“编辑”）、`EditFamilyForm.tsx`、`JoinByCodeCard.tsx` 及各自的测试。
- **用到的接口**：`getCurrentFamily`、`currentLedger()`（创建成功之后刷新页面，页头会变）。
- **产出的接口**：无（组件只在本 feature 里用）。
- **要写的测试**：WEB-U02 到 WEB-U07（没有家庭的页面、创建表单的校验和提交、已属于家庭时的错误、邀请码的输入和规范化、头像的选择）、WEB-U08 和 WEB-U09 里“家庭信息”这一块的部分（管理员有“编辑”，成员没有）、WEB-U15（编辑家庭信息）、WEB-U43（家庭页的登录保护：没登录转到登录页，`next` 是 `/family`）、WEB-U44 的前两个表单（创建家庭、编辑家庭信息：提交中再提交只发一次）；`app/(app)/family/page.test.tsx`（照 `(app)/layout.test.tsx`：没有家庭的用户看到两张卡片）。
- **怎么验证**：上面那串命令；在真实运行的应用里用没有家庭的账号打开 `/family`。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 写 `server-api`、`api`、头像、两个表单和页面
  - [ ] 跑同一个命令，确认通过；在真实运行的应用里创建一个家庭，看页头和页面
  - [ ] 提交：`feat(web): 加上家庭页的创建家庭、编辑家庭信息和凭邀请码加入的入口`

### Task 14：家庭页（有家庭时）：成员、邀请、成员档案、退出与解散

- **改哪些文件**：修改 `app/(app)/family/page.tsx`（补齐五块；管理员另取 `GET /families/current/invitations/active`——404 当作没有邀请，不抛）、`features/family/server-api.ts`（加成员列表、档案列表、有效邀请）、`features/family/api.ts`；新建 `features/family/components/` 下的 `MemberList.tsx`（移除）、`InvitationPanel.tsx`（生成、重新生成、邀请码 4 位一组、复制、链接、二维码、有效期至）、`MemberProfileList.tsx`、`MemberProfileForm.tsx`（新增和编辑共用）、`LeaveFamilyButton.tsx`、`TransferAdminForm.tsx`、`DissolveFamilyForm.tsx`、`use-family-action.ts`（名字实现者定：做完一个动作就 `router.refresh()`，照 `lib/use-item-action.ts`）及各自的测试；`package.json` 加依赖 `qrcode.react` 4.2.0（`pnpm add qrcode.react@4.2.0`，锁文件一起提交）。
- **用到的接口**：`useFormSubmit`（四个新表单）、`useItemAction` 的做法（先弹确认框再发请求）、`App` 的 `notification`（复制失败、动作失败时的说明怎么显示，照现有的做法）、`selectCurrentLedger`（主动退出和解散成功之后先把当前账本切到个人账本再刷新）、`formatDateTime`（会话时间的显示；邀请的有效期至用 `YYYY-MM-DD HH:mm`，时区取浏览器的设置）。
- **产出的接口**：无。
- **要写的测试**：WEB-U08、WEB-U09（有家庭的页面：成员、邀请、档案、退出与解散各块按角色显示）、WEB-U10 到 WEB-U14（邀请的展示、重新生成、家庭已满、复制失败、移除成员）、WEB-U16 到 WEB-U23（转让、退出、解散的确认框和请求；档案的新增、归档、取消归档、删除、编辑）、WEB-U44 的第三个表单（新增档案）；页面级测试补“有家庭的用户看到五块”。
- **怎么验证**：上面那串命令，加 `pnpm audit --audit-level high --registry=https://registry.npmjs.org` 通过；在真实运行的应用里用管理员和成员两个账号各打开一遍 `/family`（二维码用手机扫一次，打开的是加入页）。
- **步骤**：
  - [ ] `pnpm add qrcode.react@4.2.0`；跑 `pnpm audit --audit-level high --registry=https://registry.npmjs.org`
  - [ ] 写测试，跑，确认失败
  - [ ] 写五个块和它们的组件
  - [ ] 跑同一个命令，确认通过；在真实运行的应用里用两个账号各看一遍
  - [ ] 提交：`feat(web): 加上家庭页的成员、邀请、成员档案、退出与解散`

### Task 15：加入页；登录和注册带着回到加入页

- **改哪些文件**：新建 `app/(public)/join/page.tsx`（要登录：`requireUser`；读 `?code=`）、`features/family/components/JoinFamilyForm.tsx`（三步：校验邀请、选档案、加入）和它的测试；修改 `app/(public)/register/page.tsx`（读 `?next=`，`safeNextPath` 之后交给表单）、`features/auth/components/RegisterForm.tsx`（加 `next` 属性：注册成功之后回 `next`，照 `LoginForm` 的做法）、`features/auth/components/LoginForm.tsx`（“注册”的链接带上 `next`）及它们的测试。
- **用到的接口**：`POST /invitations/check`、`POST /invitations/accept`（`features/family/api.ts`）、`safeNextPath`、`lib/auth.ts` 的 `requireUser`（它转去登录时带的 `next` 来自 `x-pathname`，Task 12 已经带上查询串）。
- **产出的接口**：无。
- **要写的测试**：WEB-U24 到 WEB-U29（加入页的三步、各种不通过的原因、没有 `code`、没登录打开时转到登录页并且 `next` 带着 `code`、“注册”的链接带着同一个 `next`、站外的 `next` 回退成首页）、WEB-U44 的第四个表单（加入）；`RegisterForm.test.tsx`、`LoginForm.test.tsx` 里现有的用例都过。
- **怎么验证**：上面那串命令；在真实运行的应用里用一个没登录的浏览器窗口打开一条邀请链接，登录之后回到加入页并看到家庭名称；再走一遍“没注册的先用注册邀请码注册，注册之后回到加入页”。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 写加入页和表单；注册页、注册表单、登录表单补上 `next`
  - [ ] 跑同一个命令，确认通过；在真实运行的应用里走一遍没登录打开链接的流程
  - [ ] 提交：`feat(web): 加上加入页，登录和注册之后带着邀请码回来`

### Task 16：交易页面的成员：记账、编辑、详情、列表、筛选

- **改哪些文件**：修改 `app/(app)/transactions/new/page.tsx`、`transfers/new/page.tsx`、`transactions/[transactionId]/page.tsx`、`transactions/page.tsx`（当前账本是家庭账本时多取成员档案，作为属性交给表单和列表；个人账本不取）、`features/transactions/components/RecordTransactionForm.tsx`（“成员”下拉）、`TransactionForm.tsx`（同上；这一笔的档案已归档时保留并注明）、`TransactionDetail.tsx`（多一行“成员”）、`TransactionList.tsx`（每行多成员的姓名；行链接和地址带 `member`）、`TransactionFilters.tsx`（“成员”多选）、`features/transactions/test-fixtures.ts`（`aMemberProfile`）及各自的测试。
- **用到的接口**：`currentLedger()`（Task 12）、`features/family/server-api.ts` 的 `listMemberProfiles(includeArchived)`、`search-params.ts` 的 `member`（Task 12）、`defaults.memberProfileId`（Task 9 之后 `pnpm gen:api`）。
- **产出的接口**：无。
- **要写的测试**：WEB-U34 到 WEB-U40（记一笔的“成员”、个人账本没有、编辑页保留已归档的、不改成员直接保存、转账没有、详情和列表显示成员、筛选栏的“成员”多选）；F-002、F-003 的表单和列表的用例都过（个人账本下页面不变）。
- **怎么验证**：上面那串命令；在真实运行的应用里用家庭账本和个人账本各把记一笔、编辑、详情、流水页打开一遍；收尾时在真实浏览器里把编辑流程不改字段直接保存走一遍。
- **步骤**：
  - [ ] 跑 `pnpm gen:api`，确认 `RecordTransactionRequest` 和 `TransactionResponse` 里多了成员档案的字段
  - [ ] 写测试，跑，确认失败
  - [ ] 改四个页面、五个组件和夹具
  - [ ] 跑同一个命令，确认通过；在真实运行的应用里两种账本各看一遍
  - [ ] 提交：`feat(web): 让家庭账本里的记账、编辑、详情、流水和筛选带上成员`

## 6. 端到端、文档与收尾

### Task 17：端到端用例；持续集成的注册限流调到 30

- **改哪些文件**：新建 `apps/web/e2e/family.spec.ts`（一个串行分组，`beforeAll` 经接口注册两个人，三条用例各自登录）；修改算注册预算的注释，三处一起改：`.github/workflows/ci.yml`（阈值 20 改成 30，注释里的 PR 冒烟 10 次、最坏 17；全量 13 次、最坏 27）、`apps/web/e2e/auth.spec.ts` 和 `accounts.spec.ts`、`categories-and-search.spec.ts` 的文件头、`playwright.config.ts` 里“每分钟 5 次”的旧说法。
- **用到的接口**：`e2e/support.ts` 的 `registerThroughApi`、登录的辅助（照 `accounts.spec.ts`）；三条用例的步骤照用例表（E2E-18 里乙在一个没登录的浏览器上下文里打开邀请链接再登录——验证回跳带着 `code`）。
- **产出的接口**：无。
- **要写的测试**：E2E-18（标 `@smoke`）、E2E-19、E2E-20。
- **怎么验证**：`pnpm test:e2e family` 在本机的整套环境里（接口服务的 jar、5433 的库、3000 的 `next start`，起法照 F-002 的 Task 15；跑之前停掉自己起在 3000 上的前端服务，配置里 `reuseExistingServer` 会复用它）三条通过；`pnpm test:e2e` 全部通过（F-001 到 F-003 的 18 条不变）；在浏览器里核一遍 E2E-18 的几步。
- **步骤**：
  - [ ] 写三条用例，跑，确认失败
  - [ ] 对着实现修到通过（实现有问题回到对应的任务修，不在这条用例里绕）
  - [ ] 用一次故意失败的运行数注册的次数（让一条用例必然失败、开着重试，只跑这个文件，看库里多出来的用户数或接口服务的日志）：数出来和预算的算法对不上，就在这一步把限流调够，并在执行记录里写明
  - [ ] 改三处预算的注释和阈值；跑全部端到端
  - [ ] 提交：`test(web): 加上家庭与成员的三条端到端用例`

### Task 18：文档同步

- **改哪些文件**（照技术设计第 6 章的清单，产品负责人在设计评审里确认之后才动）：`docs/product/问题与澄清记录.md`（新增一条：6 个产品规则的决定、29 项默认处理和这份清单的确认；升到 v0.13）、`docs/product/specs/01-账号家庭与账本.md`（6 处更正；升到 v0.3）、`docs/product/specs/00-总览.md`（3.2 节的状态图加注；升到 v0.3）、`features/F-004-family/requirements/README.md`（验收 26 的措辞；版本和修订记录）、`docs/technical/接口契约.md`（2.2 节、2.3 节、第 3 章、第 5 章；升到 v0.8）、`docs/technical/数据模型.md`（3.9 节、第 5 章；升到 v0.7）、`docs/technical/总体架构.md`（3.3、3.7 节、横切组件；升到 v0.6）、`docs/technical/安全设计.md`（4.1 节、第 10 章、第 11 章；升到 v0.7）、`docs/technical/部署架构.md`（4.1 节的环境变量；升到 v0.6）、`docs/technical/README.md`（文档一览的版本号）、`standards/数据库规范.md`（2.1 节的示例表名）、`standards/代码规范.md`（3.5 第 5 条、3.6 第 2 条；4.3 节）、`standards/接口设计.md`（5.3 节的模块码清单补 `CAT`、`TAG`——决策 18；升到 v0.4）、`CLAUDE.md`、`services/api/README.md`、`apps/web/README.md`、F-003 的技术设计和测试文档、F-001、F-002 的文档（设计第 6 章第二张表列的那几处）。版本号在动笔之前对着每份文档的修订记录核一遍，这里写的都是估计。
- **做什么**：逐条照清单改，每处升一个小版本、在修订记录里记一行；清单之外发现的连带问题不改，报告里列出来。产品文档的改法照 Q-41 那次的写法。
- **怎么验证**：`python3 scripts/check-docs.py` 四项核对通过（先导出 UTF-8 的 `LANG`）。
- **步骤**：
  - [ ] 改问题与澄清记录和两份产品规格、本 feature 的需求规格
  - [ ] 改五份技术文档、三份规范
  - [ ] 改两个 README、`CLAUDE.md` 和前三个 feature 的文档
  - [ ] 跑 `check-docs.py`
  - [ ] 提交：`docs: 同步 F-004 涉及的文档`

### Task 19：收尾：整条分支的评审、执行记录、测试与验收、PR

- **做什么**：整条分支的评审按范围拆开（接口服务的领域和并发、接口服务的接口和安全、前端、文档），每一路的发现先对着代码核实再改；执行记录写全（每个任务的结果、执行中的调整）；[测试与验收](../testing/README.md)（覆盖率、端到端的结果、遗留问题表；手工验收 MAN-26 到 MAN-33 的要点写进去，合并后由产品负责人在测试环境核对）；[技术决策记录](../adr/README.md)里决策 10 说的“遗留问题里记一条”落下来；`features/README.md` 的状态改成“测试中”，`features/F-004-family/README.md` 的名片和关联的 PR；开 PR（正文照前三个 feature 的写法：做了什么、怎么验的、遗留什么），等四项检查（文档、前端、接口服务、端到端）通过。
- **怎么验证**：两个代码库的全部检查通过；`gh pr checks` 四项通过；合并之后盯 main 上的全量运行；合并后 main 上的全量运行通过之后做文档 PR。
- **步骤**：
  - [ ] 四路评审，逐条核实、修改
  - [ ] 写执行记录、测试与验收、更新两个 README
  - [ ] 推送、开 PR、等四项检查
  - [ ] 控制者用 squash 合并；盯 main 上的全量运行

## 7. 用例到任务的对照

自动化的用例一共 246 条（八份用例里去掉 8 条手工的）。每条落在能让它跑起来的那个任务里；一条用例分几段写的，写明每一段在哪个任务。

| 任务 | 落在这里的用例 |
|---|---|
| 1 | FAM-D12 |
| 2 | FAM-U01 到 FAM-U23；FAM-D01（先按当时的迁移数）、FAM-D02 到 FAM-D10、FAM-D14、FAM-D15 |
| 3 | FAM-U24、FAM-U25；PER-U01 到 PER-U07；PER-I05 到 PER-I08 |
| 4 | FAM-U26；FAM-D11、FAM-D13、FAM-D16（FAM-D01 在这里收紧到 15 条迁移）；TXM-I21 |
| 5 | FAM-I01 到 FAM-I32；FAM-I14 的第一段（`/families/current` 下的 5 个接口）；PER-I04、PER-I09、PER-I10、PER-I12 到 PER-I14；PER-I15、PER-I16 的第一段（当前家庭、成员列表、账本列表） |
| 6 | FAM-I33 到 FAM-I45；FAM-I14 的第二段（转让、解散）；PER-I11 |
| 7 | PROF-I01 到 PROF-I21、PROF-I23；FAM-I14 的第三段（成员档案的 6 个接口）；PER-I15、PER-I16 的第二段（成员档案的列表、修改） |
| 8 | INV-U01、INV-U02；INV-I01 到 INV-I36；PROF-I22；FAM-I14 的第四段（生成邀请、查看有效邀请）；PER-I15 的第三段（`invitations/active`） |
| 9 | TXM-I01 到 TXM-I20；PROF-I13 里响应的 `memberProfileName` |
| 10 | F3-U01、F3-U02、F3-I01 |
| 11 | PER-I01 到 PER-I03；FAM-I03 |
| 12 | WEB-U01、WEB-U30 到 WEB-U33、WEB-U41、WEB-U42、WEB-U45；F3-U03 |
| 12a | FAM-I46（契约里可空的对象引用写成 `anyOf` 两支；计划之外插入的修正，见执行记录） |
| 12b | WEB-U46（站内导航时的账本核对；Task 17 的端到端用例找出来的，计划之外插入的修正，见执行记录） |
| 13 | WEB-U02 到 WEB-U07、WEB-U15、WEB-U43；WEB-U08、WEB-U09 里“家庭信息”这一块；WEB-U44 的前两个表单（创建家庭、编辑家庭信息） |
| 14 | WEB-U10 到 WEB-U14、WEB-U16 到 WEB-U23；WEB-U08、WEB-U09 的其余各块；WEB-U44 的第三个表单（新增档案） |
| 15 | WEB-U24 到 WEB-U29；WEB-U44 的第四个表单（加入） |
| 16 | WEB-U34 到 WEB-U40 |
| 17 | E2E-18、E2E-19、E2E-20 |
| 18、19 | 不落自动化的用例；手工验收 MAN-26 到 MAN-33 的要点由 Task 19 写进测试与验收 |

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.2 | 2026-12-29 | 执行中的调整见[执行记录](../execution/README.md)：插入 Task 12a（契约里可空的对象引用）和 Task 12b（站内导航时的回退提示，Task 17 的端到端用例找出来的）、Task 17 另加的限流配置（`ci.yml` 的 `.env.ci` 和 `deploy/compose.yaml` 的登录限流）、Task 4 的 `LedgerDataPurgeService` 由接口改成类（正文已改）、各任务里记录的小调整；第 7 节的对照表加 Task 12a、Task 12b 两行；第 1、2 节“带重试最坏 27”改成 29（算法统一成两个串行分组，见执行记录 Task 17）；Task 18 一节里默认处理的项数是 29，不是 30（Task 18 数出来的） |
