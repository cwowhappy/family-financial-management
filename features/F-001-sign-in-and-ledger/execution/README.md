# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.2 |
| 整体进度 | 已完成 7 个，共 23 个 |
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
- **遗留的问题**：中文注释折行处的空格（见评审结果）。时钟用 `Clock.tick` 截断到微秒，当时没发现它在 JDK 21 上调用 `millis()` 会除以零，由 Task 2 修掉

### Task 2

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 15:36 到 16:30
- **提交**：`32a9a94`（实现），`8b2c2f7`（评审后的修复）
- **测试的命令和结果**：`./gradlew test --tests '*account*'` 通过；`./gradlew spotlessApply check` 在修复后又完整跑了一遍，通过（架构规则、13 个测试类 116 个测试、覆盖率的底线），结果记录的时间是提交之前（16:26 之前）
- **评审结果**：需要修，一轮修复后复审通过。重要 2 条：`User` 从数据库读出时补回的时钟又用了会除以零的 `Clock.tick`，统一成 `shared/domain/MicrosecondClock`；弱口令清单的声明里缺 MIT 的版权行和许可正文，照原文补上。轻微 4 条，改了 3 条（`save` 返回受管实例的契约、`validate` 对空值的防护、时钟的相等性），1 条不改（测试和生产代码各有一份读清单的逻辑，评审认为可以接受）。复审确认全部解决，修复没有引入新问题
- **和计划不一致的地方及原因**：
  - 时钟的实现和 Task 1 不同。`Clock.tick` 在跳动间隔小于一毫秒时 `millis()` 会除以零（JDK 21），用真实的时钟生成标识必然失败，是集成测试里暴露的。换成 `shared/domain/MicrosecondClock`，语义不变（按纪元对齐截断到微秒）。这个缺陷在本机复现过
  - 仓储没有用 Spring Data 默认的 `save`。主键由应用赋值，默认的 `save` 会把没保存过的聚合当成已有的去合并，合并出来的副本丢掉了聚合里瞬态的时钟。聚合上加“是否已保存”的标记，仓储的实现据此选 `persist` 或 `merge`；事务用 `TransactionTemplate`，有外层事务时加入（代码规范 3.8 不允许在 application 层之外写 `@Transactional`）。评审核对了 Task 10 在事务里调用时的行为，成立
  - 弱口令清单的取法。计划指名的文件在 2025-05-08 被 SecLists 作为重复文件移除，两个来源都取不到。改从移除前的提交 `2d5dc750` 取同一仓库同一路径的文件，清洗规则不变，另按字典序排序；来源、清洗规则和 MIT 许可的全文写在文件头。用同一份原文件重新清洗后逐行比对过，内容一致
  - `resetPasswordByOperator` 除了清零计数，还清掉了锁定期。计划只写了前者；运维重置的目的就是让被锁的用户能用临时密码登录
  - 多写了一个测试 `updatesLoadedUser`，覆盖读出后修改再保存的路径
- **遗留的问题**：
  - 测试样例 `sample/domain/SampleItem`（在 `src/test` 里）还有一份 `Clock.tick` 的截断，没有人对它调 `millis()`，不影响使用。留给整体评审决定要不要统一
  - `PasswordPolicyDomainService` 和 `WeakPasswordListTest` 的注释还写着“跳过第一行”，现在清单头部是 23 行注释。行为正确，只是措辞过时
  - `User` 读出时补回的时钟是系统时钟，不是应用里的 `Clock`。到 Task 3 用上 `TestClock` 之后，集成测试里读出的用户修改后保存，`updated_at` 是真实的时间。本 feature 没有用例断言它

### Task 3

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 16:32 到 17:11
- **提交**：`0380bb5`（实现），`e8a8987`（评审后的修复）
- **测试的命令和结果**：`./gradlew test --tests '*account*'` 通过；`./gradlew spotlessApply check` 在修复后又完整跑了一遍，通过（架构规则、18 个测试类 138 个测试、覆盖率的底线），结果记录的时间是提交之前（17:07 之前）
- **评审结果**：通过，另有重要 2 条、轻微 5 条，一轮修复后复审通过。重要：`SessionToken` 默认的 `toString()` 会打印令牌的明文，改成不含明文并加了测试；登录失败计数的适配器用了 `@Component`，全局约束要求网关的实现用 `@Bean` 在 config 里装配，已改。轻微 5 条都改了：令牌不按值比较的说明、批量撤销的语义写到领域接口、批量更新在同一个事务里留下旧快照的警告、审计日志的用例先清空再断言、审计日志的对象名截断到列宽
- **和计划不一致的地方及原因**：
  - 修改了 `config/AccountConfig`，它不在任务说明的文件清单里。全局约束要求网关的实现用 `@Bean` 在 config 里装配，约束优先于文件清单
  - `AuditLog.record` 把 `target` 截断到 64 个码点。登录失败时记的是没有校验过的输入，超过列宽会让插入失败，而那正是这张表要记录的场景。计划没写，是评审提出的
  - `revokeAllByUserId`、`revokeOthers` 只撤销还没撤销的会话，返回值只计新撤销的行。计划没写，按技术设计取的
  - 比计划多三个测试：`fromCookie` 的正向路径、`userAgent` 的截断、`revokeAllByUserId` 的断言
- **遗留的问题**：
  - 用例 ACC-D11（查 `pg_indexes` 核对索引）和 ACC-D12（列和可空性对照设计）没有落到任何测试方法上。计划只在 Task 7、Task 8 安排了索引断言，`users`、`sessions`、`audit_logs`、`currencies` 四张表没有覆盖。Task 8 追加一个覆盖全部表的核对测试，见该任务的记录
  - 三条批量更新没有加 `clearAutomatically`，加了会把外层事务里还没写入的修改一起清掉。到 Task 5，应用服务在同一个事务里先读会话再批量更新时要重新读取，这一点已经写在 `SessionRepository` 的注释里

### Task 4

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 17:12 到 17:38
- **提交**：`fdd54ea`（实现），`da118a6`（评审后的加固）
- **测试的命令和结果**：`./gradlew test --tests '*SameOriginRequestFilterTest'` 通过；`./gradlew spotlessApply check` 在加固后又完整跑了一遍，通过（架构规则、20 个测试类 165 个测试、覆盖率的底线），结果记录的时间是提交之前（17:29 之前）
- **评审结果**：通过，另有轻微 3 条，一轮修复后复审通过。三条都改了：带路径、查询串等附加部分的 `Origin` 判为不同源；方法名先转成大写再判断（评审者原以为不规范的方法名会得到 405，实现者核对后发现独立环境的 MockMvc 会把它匹配到控制器，所以这条是必要的）；补上放行值、只差主机、未知协议三个场景的用例
- **和计划不一致的地方及原因**：
  - 新增 `shared/api/SameOriginRequestFilterIntegrationTest.java`，不在任务说明的文件清单里。现有的集成测试都走测试专用的安全链（`/api/v1/test/**`），不经过主链；实现者做过的一次真实链路核对是临时测试，跑完就删了，评审者无法复核。留成正式测试，顺带断言这个过滤器没有被当作 Servlet 的过滤器再注册一遍
- **遗留的问题**：
  - 转发头的配置（`server.forward-headers-strategy: native`）按计划在 Task 5 加。加上之前，放在反向代理后面时，浏览器发来的 `Origin` 和请求自己的协议、主机、端口对不上，带 `Origin` 的改状态请求都会被拒

### Task 5

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 17:39 到 18:13
- **提交**：`99fc228`（实现），`f15a8ea`（评审后的修复）
- **测试的命令和结果**：`./gradlew test --tests '*SessionAuthenticationIntegrationTest' --tests '*SessionCookiesTest'` 通过；`./gradlew spotlessApply check` 在修复后又完整跑了一遍，通过（架构规则、22 个测试类 182 个测试、覆盖率的底线），结果记录的时间是提交之前（18:09 之前）
- **评审结果**：需要修，一轮修复后复审通过。重要 1 条：`WebConfig` 为了关掉自动注册，直接引用了基础设施层的两个过滤器类，和技术设计 2.4 节“config 不引用基础设施层”相抵，改成和 `SecurityConfig` 一样按名字用 `@Qualifier` 拿、类型写 `OncePerRequestFilter`。轻微 3 条也改了：明文续期的响应断言不带 `Secure`；补“必须先改密码”的五个变体用例；取会话的写法。评审者裁定保留两处：过滤器调用接口层的 `SessionCookies`；三个过滤器先后顺序相同，靠排序的稳定性保证先后
- **和计划不一致的地方及原因**：
  - 比计划多一个表驱动用例：必须先改密码时，带尾斜杠的、大小写不同的、换了方法的、`GET` 形式的退出登录都是 403。计划没有点名，评审提出的
- **遗留的问题**：
  - “必须先改密码时放行三个接口”只验证了反例。放行的正例等 Task 10、Task 11 的控制器落地后，随 ACC-I43、ACC-I60 验证
  - 过滤器续期时调用 `account/api/SessionCookies`，是基础设施层依赖接口层的一处例外。这是技术设计安排的位置，挪到基础设施层会让控制器反过来依赖它。Task 22 改文档时写明这是例外
  - 技术设计 2.4 节“config 不引用基础设施层”写在过滤器装配的上下文里；`AccountConfig` 按全局约束装配网关的实现时必须引用实现类。Task 22 改文档时把这句话的范围写准
  - 必须先改密码的用户访问三个接口之外的任何地址（包括公开的注册地址）都是 403，和技术设计 2.2 节一致。Task 10 写登录的用例时要知道这一点

### Task 6

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 18:14 到 18:34
- **提交**：`16d33e8`（实现），`9b9d9e7`（评审后的修复）
- **测试的命令和结果**：`./gradlew test --tests '*ratelimit*'` 通过；`./gradlew spotlessApply check` 在修复后又完整跑了一遍，通过（架构规则、24 个测试类 191 个测试、覆盖率的底线），结果记录的时间是提交之前（18:32 之前）
- **评审结果**：通过，另有重要 1 条、轻微 2 条，一轮修复后复审通过。重要：限流器的构造器没有校验两个上限参数至少为 1，配置写成 0 时限流会静默失效，已加校验和测试。轻微两条是测试里的整理（没用到的常量、断言里的字面量），已改
- **和计划不一致的地方及原因**：
  - 过滤链里的位置。计划只说“放到过滤链的最前面”。实现把它锚在 Spring Security 自带的 `AbstractPreAuthenticatedProcessingFilter` 之前，序号严格小于其余三个过滤器，既不引用项目里的类，也不依赖序号相同时排序的稳定性
- **遗留的问题**：
  - “限流先于同源检查”没有端到端的断言。Task 10 的登录集成测试里补一条有判别力的：额度耗尽后发一个同源检查会拒绝的请求，期待 429 而不是 403
  - 表满时淘汰最久没用的地址，用大量伪造地址可以挤掉自己的键、重新计数。这是有上限的表的固有代价，和决策 02 的取舍一致；多实例时按安全设计换成集中的实现

### Task 7

- **执行人**：实现由一个子代理完成，评审和修复后的复审由另外两个子代理完成
- **时间**：2026-12-26 18:35 到 19:03
- **提交**：`06a20b7`（实现），`87d3e47`（评审后的修复）
- **测试的命令和结果**：`./gradlew test --tests '*ledger*'` 通过；`./gradlew spotlessApply check` 在修复后又完整跑了一遍，通过（架构规则、27 个测试类 287 个测试、覆盖率的底线），结果记录的时间是提交之前（19:00 之前）
- **评审结果**：通过，另有轻微 2 条，一轮修复后复审通过。`createPersonal` 没有强制创建人非空（报告里写成了必填，和代码不符），已加校验和测试；示例账本的取值和两个空值分支没有用例，已补
- **和计划不一致的地方及原因**：没有。计划和技术设计没写明的六处取值，实现者提出来，评审逐条核对后确认：
  - 聚合的不变量（归属、本位币）被违反时抛 `IllegalArgumentException`。设计的错误码表里没有对应的业务错误码，这也不是接口会返回的错误，和已有聚合的前置条件写法一致
  - 示例账本的权限按个人账本所有者那一列取值，其它角色一律不可以。依据是技术设计 1.3 节和 GR-02
  - 两个带条件的唯一索引，设计没有给名字，按数据库规范取了 `ux_ledgers_owner_user_id_active` 和 `ux_ledgers_family_id_active`。Task 22 改文档时把名字补进技术设计 3.2 节
  - `JpaEnabledCurrencies` 在任务说明的清单里，但还没有调用方（从表的行随聚合保存）。保留，写路径必须经过聚合
  - `getCreatedBy()` 返回 `Optional`，因为系统生成的示例账本没有创建人
  - 预置的人民币行用固定的标识和字面量的时间
- **遗留的问题**：
  - 聚合还没有修改的方法，读出后再保存这条路径对从表的行（不重复、不丢）只有注释上的约定，没有测试。Task 9 出现修改账本的方法时补一个往返用例
  - `JpaEnabledCurrencies` 到 F-005 仍然没有用处的话，随清单的修订删掉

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
