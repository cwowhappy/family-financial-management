# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.2 |
| 整体进度 | 已完成 1 个，共 23 个 |
| 提交的范围 | 分支 `feature/f-001-sign-in-and-ledger`，从 `926be91` 之后起 |
| PR | 还没有 |

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后选定）：每个任务由一个新的子代理实现，它提交之后由另一个子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。每个任务的记录写明执行人是实现它的子代理、评审的结果、和计划不一致的地方。

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 2、7、8、9、10、12 | `UuidV7Generator.next()`、`Clock`、`config/DomainConfig` | 一致。聚合在构造时接收标识；应用服务（Task 9、10）调用生成器。Task 2、7 在 `DomainConfig` 里追加两个领域服务的装配 |
| 2 → 3、5、9、10、11、12 | `User`、`Username`、`UserRepository`、`PasswordHashGateway`、`PasswordPolicyDomainService`、`AccountErrorCode`、领域异常 | 一致。计划评审后领域服务去掉了 `@Service`（P-02） |
| 3 → 5、10、11、12、13 | `Session`、`SessionToken`、`AuditLog`、`SessionRepository`、`AuditLogRepository`、`LoginFailureGateway`、`TestClock`、`TestClients`、`TestAccounts` | 一致。`LoginFailureGateway.remainingLock` 在 Task 10 加；`TestAccounts.create` 的两个重载都在 Task 3 定义（P-14） |
| 2、3、7、8 之间的迁移 | `V0002` 到 `V0008` | 序号改成和开发的先后一致（P-06）；每张表都在对应实体出现的那个任务里建（`ddl-auto: validate`）；`ledger_selections` 在 Task 7 的 `V0006` 里建（P-01） |
| 4 → 5、6 | `SameOriginRequestFilter`、`SecurityConfig`、`WebConfig` 里关掉自动注册的做法 | 一致。`ApiAccessDeniedException` 已删掉，过滤器各自写响应（P-04）；Task 6 照 Task 4 的做法关掉 `RateLimitFilter` 的自动注册（P-13） |
| 5 → 6、9、10、11 | `CurrentUser`、`SessionAuthenticationFilter`、`PasswordChangeRequiredFilter`、`SessionService.touch`、`SessionCookies`、`x-pathname` | 一致。`mustChangePassword` 的来源是认证结果里的 `CurrentUser` |
| 7 → 8、9 | `Ledger`、`LedgerRepository`、`PermissionMatrixDomainService.allows` | 一致。矩阵的取值表在 Task 7 里逐格写明，`MANAGE_LEDGER_SETTINGS` 对个人账本的所有者是 true |
| 8 → 9、10 | `CategorySetupService.copyPresetCategories(UUID)`、`CategoryTemplateRepository.findAllOrdered()` | 一致。在 `LedgerService.createPersonalLedger` 的事务里调用（BR-09） |
| 9 → 10、11、18 | `LedgerService.createPersonalLedger`、`LedgerAccessService.requireAccess`、`LedgerSelectionService.select`、`LedgerResponse`、`LedgerListResponse`、`CurrentLedgerResponse`、`account/api/UserController` | 一致。`UserController` 在 Task 9 创建，Task 11 修改（P-20） |
| 10 → 11、12、13、14 | `UserResponse`、`ClientInfo`、`LoginResult(user, tokenValue)`、`AuditLogService`、`SessionService.issue`、`revoke`、`touch` | 一致。`LoginResult` 带的是令牌的字符串，接口层不碰领域对象（P-03） |
| 11 → 12、13 | `SessionService.revokeOthers`、`revoke`、`listUsable`、`UserService.changePassword` | 一致 |
| 14 → 15、21 | `services/api/openapi.json`、`gradle.lockfile`、`scripts/check-vulns.py`、`ci.yml` 的接口服务任务 | 一致。Task 15 从 `apps/web` 出发用 `../../services/api/openapi.json`（P-07） |
| 15 → 16、17、18、19 | `x-nonce`、`x-pathname`、`Providers`、`types.gen.ts`、ESLint 的规则 | 一致。`proxy.ts` 把 CSP 同时写进请求头和响应头（P-09）；hey-api 输出到目录（P-08） |
| 16 → 17、18、19 | `requireUser()`、`getCurrentUser()`、`safeNextPath`、`fieldErrorsOf`、`formErrorOf`、三个功能的 `api.ts` | 一致。`requireUser()` 以 `mustChangePassword` 为准（P-05） |
| 17 → 18 | `src/components/PublicLayout.tsx`（公开页面和改密码页共用）、`SystemStatus` 的位置 | 一致。`SystemStatus` 在 Task 17 挪到公开页面的页脚，旧的首页在 Task 18 删除 |
| 18 → 19 | `ChangePasswordForm`、`AppShell`、`current-ledger.tsx` | 一致 |
| 20 → 21 | 环境变量 `E2E_REGISTRATION_INVITE_CODE`、`E2E_TEMP_PASSWORD`；运维命令的输出格式 | 一致。邀请码都是 `ci-only-invite-code-000000`；输出恰好两行，`临时密码：` 一行用来取值（P-16） |
| 21 ↔ 14 | `.github/workflows/ci.yml` | Task 14 改接口服务任务，Task 21 改前端和端到端任务，互不重叠 |

核对中发现的问题都已改进计划，记在[计划评审](../plan/评审.md)里。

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
- **时间**：2026-12-26 15:19 到 15:35
- **提交**：`828a669`
- **测试的命令和结果**：`./gradlew test --tests *UuidV7GeneratorTest` 先失败后 3 个全过；`./gradlew spotlessApply check` 通过（10 条架构规则、63 个测试、覆盖率的底线），结果记录的时间是 15:29
- **评审结果**：通过，一轮。评审者自己对照 RFC 9562 核对了标识的位布局。轻微 1 条延后：google-java-format 在中文注释折行处插了空格，格式以工具为准，不手工改回
- **和计划不一致的地方及原因**：无
- **遗留的问题**：中文注释折行处的空格（见评审结果）

### Task 2

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 3

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 4

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 5

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 6

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 7

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 8

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 9

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 10

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 11

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 12

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 13

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 14

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 15

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 16

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 17

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 18

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 19

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 20

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 21

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 22

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：

### Task 23

- **执行人**：
- **时间**：
- **提交**：
- **测试的命令和结果**：
- **评审结果**：
- **和计划不一致的地方及原因**：
- **遗留的问题**：
