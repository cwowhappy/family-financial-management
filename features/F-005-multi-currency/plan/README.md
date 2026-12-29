# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.4 |
| 日期 | 2026-12-30 |
| 状态 | 已通过（2026-12-29） |
| 依据 | 技术设计 v0.1、测试用例 v0.1 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。依据的需求规格 v0.1（51 条验收标准）、技术设计 v0.1、决策记录 v0.1 和测试用例 v0.1 都已通过（2026-12-29）。四个产品问题产品负责人已于 2026-12-29 逐个确认（需求规格第 3 章补充说明第 1 到 3 条）：M1 不做更换本位币、账本固定人民币做本位币（决策 07），本计划不含更换本位币与重算的步骤；账本设置的名称、图标不做；输入的小数位超过币种的规定时拦下、不自动舍入。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：账本有了本位币和启用的币种，在账本设置页里改；系统每天更新各启用币种对本位币的汇率；记一笔可以用外币（原币金额、汇率、实际扣款金额），汇率可以按笔手动改、也可以恢复自动；实扣大于折算的差额可以记一笔手续费；两个币种不同的现金账户之间转账，折算差额自动记成汇兑收益或汇兑损失；金额按币种的小数位记录、校验和显示；家庭账本的名称随家庭改名。

**做法**：接口服务先打底子（汇率表和币种种子、折算的数学、出网网关与 `fixed` 替身、按日期取汇率的查询、每日任务、集成测试的替身落点），再按依赖方向往里做：交易的多币种列和 `Money` 的收口、校验按币种 → 记外币的账（汇率、实扣、手续费）→ 跨币种转账与汇兑损益 → 账本设置（迁移、审计、聚合的规则、账本行的排它锁、编排与接口、改名联动）→ 币种清单与汇率查询的接口、余额与合计的折算 → 收尾核对契约与全量。前端先落金额的规则工厂和显示（账户表单跟着改），再做记一笔和编辑、转账表单、流水与首页的折算显示，然后账本设置页和导航；最后端到端、文档和收尾。每个任务结束时两个代码库的检查都是绿的。

**技术栈**：不变（Java 21、Spring Boot 4.1.4、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、Ant Design 6.7.5、TanStack Query、decimal.js、Vitest、Playwright）。服务端不引新的运行时依赖：出网用 spring-web 自带的 `RestClient`（`spring-boot-starter-webmvc` 已在类路径，决策 03）。前端不新增依赖。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)（自动化 137 条加手工验收 6 条），下文用“CUR-I04”“SET-I09”“FX-U03”“TRF-I02”“BAL-I01”“WEB-U61”“E2E-21”“MAN-34”这样的编号指它们。

## 1. 全局约束

每个任务的要求都包含这一节。[F-001 的计划](../../F-001-sign-in-and-ledger/plan/README.md)第 1 节、[F-002 的计划](../../F-002-accounts-and-entries/plan/README.md)第 1 节、[F-003 的计划](../../F-003-categories-and-search/plan/README.md)第 1 节和 [F-004 的计划](../../F-004-family/plan/README.md)第 1 节里仍然有效的约束（分支与提交、提交之前的检查、分层、命名、时间、“今天”、数据库、测试、前端、本机的硬约束；金额、账本的隔离、并发、幂等、已删除的交易、新实体和迁移在同一个任务里提交、余额不落库、币种的小数位经 `currency` 模块、分类的行锁、批量更新、流水的查找、家庭的行锁、端口的做法、403 和 404、接口边缘、地址栏的参数、服务端组件和客户端组件的边界）照抄适用，执行每个任务前先读那四节。仍然要用到、容易漏的几条：本机的 Docker 走 colima，连数据库的测试要先导出 `DOCKER_HOST` 和 `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`（值见 F-001 计划第 1 节）；开发库是 5433 端口的 `familyfinance`，5432 上的 `family_finance` 不是本项目的；生成的 `src/lib/api/types.gen.ts` 不格式化、不检查；`pnpm audit` 要加 `--registry=https://registry.npmjs.org`。下面只写 F-005 新增或不同的地方。

**分支与提交**：两个代码库都在分支 `feature/f-005-multi-currency` 上做；脚注写 `Refs: #17` 和 `Feature: F-005`。

**术语**：汇率聚合是 `ExchangeRate`，放 `currency/domain`；出网网关的接口 `ExchangeRateGateway`（总体架构 3.4 节预写的名字）也在 `currency/domain`，两个实现 `FrankfurterExchangeRateGateway`、`FixedExchangeRateGateway` 放 `currency/infrastructure/client`（决策 03——名字照设计 1.8 节，不用 `XxxAdapter` 的通名）。账本设置的错误码枚举叫 `SetErrorCode`，放 `ledger/domain/exception`，取值用 `SET_` 开头（决策 12；接口设计 5.3 节的模块码清单里账本设置是模块 13 的 `SET`，不新造 `LED_`），异常类叫 `LedgerSettingsException`，照 `FamilyException` 一个聚合一个异常类的写法；`CUR_` 这次不启用（设计 2.6 节：币种字典和汇率查询的失败要么是格式、要么挂在 `SET_`、要么是 `basis: "NONE"` 的正常分支）。交易的新错误码加在 `TransactionErrorCode`（`TXN_` 开头），账户的加在 `FundAccountErrorCode`（`ACT_` 开头）。

**模块依赖的方向**（`ArchitectureRules` 强制，写每个应用服务之前先画出它依赖的 bean 核一遍没有构造注入的环）：

- `currency` 是汇率的唯一供应商（总体架构 3.4 节）：`bookkeeping`、`ledger`、`account` 只用 `currency.application` 公开的服务（现状：`TransactionService`、`AccountService` 已注入 `CurrencyQueryService`，本 feature 照此注入 `ExchangeRateQueryService`、`ExchangeRateRefreshService`）；`currency` 不依赖任何业务模块。
- 端口的两处，都照 F-004 决策 04 的做法（接口在用方、实现在数据方）：`ActiveLedgerCurrenciesQuery` 接口在 `currency/application`、实现在 `ledger/application`；`CurrencyUsageQuery` 接口在 `ledger/application`、实现在 `bookkeeping/application`。
- `family` 改名时调 `ledger.application` 的 `LedgerService.renameFamilyLedger`（`family` 已依赖 `ledger.application`——建家庭时调 `createFamilyLedger`，方向不新增）。
- 依赖链核对（无环）：`LedgerSettingsService`（ledger）→ `CurrencyUsageQueryImpl`（bookkeeping，只依赖本模块仓储和 `currency.application`）；`ExchangeRateMaintenanceJobs`（currency）→ `ActiveLedgerCurrenciesQueryImpl`（ledger，只依赖 `LedgerRepository`）；`LedgerSettingsService` → `ExchangeRateRefreshService`（currency）→ 网关接口与 `ExchangeRateRepository`。环都经接口断开，没有构造注入的环。

**账本行的排它锁**（决策 08 已作废，共享锁随之撤掉；设计 1.6 节）：交易、账户的写路径不加账本行的锁，维持现状的锁次序（账户行 → 分类行；家庭操作先锁家庭行）。对账本的行加排它锁（`findForUpdate`，`PESSIMISTIC_WRITE`）的只有两处，都落在 Task 6：`LedgerSettingsService.changeSettings`（事务内，编排的第 3 步）和 `LedgerService.renameFamilyLedger`（家庭行锁之后）；`changeSettings` 只锁账本的行。锁都在事务最前段拿，次序一致，无死锁环。

**汇率的口径**（决策 01；设计 1.2.2、1.2.3 节）：`exchange_rates` 只存“源币种→本位币”的发布值，不取倒数；请求按 `base=源币种&quotes=在用的各个本位币` 分组。同币种返回 1、`asOfDate` 是请求日期、不查表。按日期取汇率一条查询实现三段规则（有那天的用那天的；没有且不早于最新用最新的；更早的返回空）。交叉汇率 = 两条到本位币的汇率相除、6 位小数 `HALF_UP`，生效日期取两条腿里较早的那天；相除和舍入只在 `ExchangeRateMath`。

**金额的口径**（决策 09、10；需求第 38、39、41 条）：金额一律 `BigDecimal`，比较用 `compareTo`，不从 `double` 构造。`Money` 收成 `multiply(factor, scale, roundingMode)` 一条路，`scale` 由调用方按目标币种的小数位传（本位币金额按本位币、差额按账户币种），一律 `HALF_UP`；中间值不舍入、只在落值时舍入。`base_amount` 的列类型 `numeric(19,2)` 不改。接口金额在 DTO 组装层 `setScale(decimals, HALF_UP)` 后输出（`AccountResponse.of`、`TransactionResponse.of`、合计的拼装），序列化器和查询层不动；汇率字段削掉列补的尾零、普通记法（`7.20` 输出 `"7.2"`）。

**出网不在事务里**（代码规范 3.8 第 4 条）：每日任务没有事务；账本设置保存后的补拉在事务外（设计 1.3 节编排的第 4 步，尽力而为），失败只记日志。网关连接超时 3 秒、读取超时 10 秒。

**替身与三个环境**（决策 04；设计 5.3、5.4 节）：`app.exchange.provider` 两个取值，`frankfurter`（真实）和 `fixed`（替身）。`fixed` 用代码内置的一张以人民币为基准的固定表（美元 7.20、欧元 7.80、日元 0.048、港币 0.92、英镑 9.10，人民币是 1），对任何日期同一个值；任意的币种对都从这张表推：源币种 S → 目标币种 Q 的值是 `表[S] ÷ 表[Q]` 按 6 位 `HALF_UP`（S 是人民币时是倒数，如 CNY→USD = 0.138889）；有一个不在表里的币种（如 SGD）抛网关异常——“取不到汇率”的用例就这么造。落点：集成测试统一标 `@IntegrationTest`，这个组合注解自带 `@ActiveProfiles("test")`（support/IntegrationTest.java，全部集成测试类经它生效），加载的就是 profile `test` 的 `application-test.yml`，`fixed` 在那里设一次即可、`AbstractIntegrationTest` 不写 `@DynamicPropertySource`；compose 测试栈和端到端的 `fixed` 在 `.env.ci` 显式设（与 `application-test.yml` 同值）；测试服务器的 `.env` 显式设 `frankfurter`；生产不得运行 `test` profile。单元测试钉 Frankfurter 适配器用 `MockRestServiceServer`。表里的值是写死在代码里的公开测试值，不含真实数据。

**集成夹具的造数**：需要“启用了外币的账本”的集成用例（BAL-I05 的 422 分支、FX-I02 起、TRF-I02 起）用 Task 3 产出的夹具 `support/TestLedgers`（名字执行时定）在前置条件里造：经 `LedgerRepository` 读出账本聚合、调聚合的 `changeSettings`、经 `LedgerRepository` 保存——不走接口（账本设置的接口到 Task 6 才有）；传入的启用清单里要有账本的本位币，聚合会拦缺本位币的清单。

**接口边缘**（设计 2.2 到 2.7 节）：`SET_`、`TXN_`、`ACT_` 开头的错误码一律 422；403、404 用通用的——别人的账本一律 403 且不带数据（`LedgerAccessService` 统一判，设计 2.7 节）。参数校验照旧是 `VALIDATION_FAILED` 加明细（`field`、`code`）；可选的布尔用包装的 `Boolean`；新字段全部可空、语义照 `memberProfileId` 的先例（该带的没带是 `REQUIRED`，不该带的带了是 `UNEXPECTED`）；响应的新字段进 `required`、可空的标 `nullable`（`NullableRefSchemasTest` 的现状规则）。写接口不要求 `Idempotency-Key`（设置不改资金，照 F-004 家庭写接口的先例）；设置接口不限流。跨站、必须先改密码的过滤照旧拦新接口。

**写死清单的测试**：加一类东西之前先找写死清单的测试，逐个核对会因为这个 feature 变的：

- `SchemaMatchesDesignMigrationTest`（`BUSINESS_TABLES`、`TABLE_LIST`、`EXPECTED_FOREIGN_KEYS`、类注释里的张数）与 `expected-columns.csv`、`expected-indexes.csv`：Task 1（18 张表、`exchange_rates` 的 8 列两条索引）、Task 3（`transactions` 的 8 个新列、两条新外键、两条新索引）、Task 6（`audit_logs.detail`）。
- `OpenApiContractTest`（`FEATURE_ENDPOINTS` 和 `@DisplayName` 里的数量，现值 51）：Task 6 加 `PUT /ledgers/{ledgerId}/settings`（52）、Task 7 加 `GET /currencies` 和 `GET /ledgers/{ledgerId}/exchange-rates`（54）。
- `TransactionsMigrationTest`：钉死 `member_profile_id` 是 `transactions` 的最后一列（F-004 遗留第 11 条），V0018 加列即红——Task 3 一并改写。
- `AuditActionsMigrationTest`（`LEGAL_ACTIONS` 十个取值）：Task 6 加 `LEDGER_SETTINGS_CHANGED` 变十一个。
- `ArchitectureRules`：不改（没有新模块；两条按模块的规则对改动自动适用），每个任务的全量检查会核。
- `application.yml`（`app.exchange.*` 四个键）与 `application-test.yml`（`fixed`）：Task 2。
- `deploy/compose.yaml`（`APP_EXCHANGE_PROVIDER` 透传一行）：Task 2；`.github/workflows/ci.yml` 的 `.env.ci`（`APP_EXCHANGE_PROVIDER=fixed`、注册限流 40、预算注释）：Task 14。
- 前端：`types.gen.ts`（`pnpm gen:api`）每个用到新类型的前端任务自己跑；`AppShell.test.tsx`（导航项数）：Task 13；`LedgerOverview.test.tsx`（币种名与合计）：Task 12；各表单的测试：Task 9、10、11；`playwright.config.ts` 与各 spec 文件头的预算注释：Task 14。

**接口文档和契约清单**：每加完一组接口或改了请求响应的字段就重新导出 `services/api/openapi.json`（`./gradlew exportOpenApi`）、更新 `OpenApiContractTest` 的端点清单，不等到收尾（F-003 执行时的教训）；`git diff services/api/openapi.json` 核对只有 F-005 的东西。前端每个用到新类型的前端任务自己跑 `pnpm gen:api`。

**地址栏的参数**：这次没有新增参数（账本设置页 `/settings/ledger` 不带参数）；已有的读法照旧只在 `src/lib/query-params.ts` 一处。

**服务端组件和客户端组件的边界**（F-003 计划第 1 节照旧）：默认是服务端组件；被服务端页面直接引用、用了 antd 的组件逐个标 `"use client"`（`Typography.Text` 这类挂在对象上的组件在服务端组件里取出来是 `undefined`，单元测试和构建照不到）。账本设置页的页面是服务端组件（取账本和币种清单），表单是客户端组件。每个前端任务收尾时在真实运行的应用里把新页面或改过的页面打开一遍，有数据、没数据、只启用人民币的账本各一次。

**端到端的注册预算**（决策 15；设计 5.7 节）：新的 `multi-currency.spec.ts` 是一个串行分组，`beforeAll` 经接口注册 2 个账号（管理员和成员），三条用例共用，其中一条标 `@smoke`。按“每个串行分组最坏跑 1 + 用例数 遍”推算：PR 冒烟 10 + 1 × 2 = 12 次、PR 最坏 17 + 2 × 2 = 21 次、全量 13 + 1 × 2 = 15 次、全量最坏 29 + 4 × 2 = 37 次——最坏值是“旧的最坏加新分组最坏的总数”（F-004 的先例 13 → 17、19 → 29），不是只加多出来的遍数；注册限流从 30 调到 40，对最坏 37 留 3 的余量。推算数在 Task 14 用一次故意失败的运行核对之后才定稿 `ci.yml` 里的注释（F-004 Task 17 的先例）；同一段里登录限流的注释（60 的阈值）一并复核。

**时间**：时间戳一律从注入的 `Clock` 取；新写的测试里不出现 `Instant.now()`、`LocalDate.now()`、`System.currentTimeMillis()`，收尾时搜一遍。集成测试里控制时间用 `support/TestClock`。定时任务的时区显式写 `Asia/Shanghai`。

**不动的东西**：`sample`、`report`、`debt`、`asset`、`insurance`、`income`、`dataimport` 的主代码不动；`account` 只动审计的动作枚举、服务方法和 `AuditLog` 的 `detail` 映射（设计 1.5 节：账户本身不改）；`shared` 只动 `Money`（删 `convert` 与写死的两位，属于 `Money` 本身）；`family` 只加改名的一步。F-001 到 F-004 已有的行为不变，除了需求写明的几处：交易、账户的相关接口多字段、金额按币种的小数位输出、`enabledCurrencies` 的输出排序、家庭改名联动家庭账本的名称。已合并的迁移不改、只追加；币种字典只增、汇率数据不删。

## 2. 重点关注

规格隐含、但容易漏测的情形。每一项都挂到了负责它的任务和用例上。

1. `exchange_rates` 的 `CHECK` 只防非正数：带标度的 `numeric(24,10)` 存入的值一律补齐到 10 位小数，`scale()` 区分不了写入精度，“最多 6 位小数”由写入前 `ExchangeRateMath` 的舍入保证——V0010 的 `exchange_rate` 列已经踩过“`CHECK` 里的标度条件恒真”的坑，这次只留 `rate > 0`。CUR-U03、CUR-D02，Task 1、2。
2. `checkAmountScale` 改造后同币种的行照旧：收入支出按交易币种核 `amount` 的小数位，`settledAmount` 非空时再按账户币种核它；“交易币种必须等于账户币种”的旧限制去掉，但同币种行为一个字不变；编辑路径过同一道。FX-U03、FX-I01，Task 3、4。
3. 取不到某一天的汇率用最近一个有数据的日期顶替（周末本就没有新发布的行，顶替是常态路径不是降级）：记账、转账的按日期取数和汇率查询接口共用 `rateToBase`/`rate` 的这一分支；请求日期早于最早一条（或成对数据完全没有）时返回空——汇率接口是 `basis: "NONE"`，记账、转账是 `TXN_EXCHANGE_RATE_REQUIRED`。CUR-U05，Task 2；CUR-I05，Task 7；FX-I11，Task 4；TRF-I02，Task 5。
4. 停用在用的币种被拒时明细带在用账户名（含已归档的账户）；本位币不能停用由聚合的 `changeSettings` 兜住（发现本位币不在传入集合里抛 `LedgerSettingsException`——判定按现有私有方法 `checkBaseCurrencyIsEnabled` 的口径，但不复用它，它抛的 `IllegalArgumentException` 会被兜成 500），应用服务不再单查一道。SET-U03，Task 3；SET-U05、SET-I05，Task 6。
5. 汇兑损益不改余额：`sumByAccountSide` 加排除 `FX_GAIN_LOSS`，`sumByToAccount` 本来就进不来损益行（它的 `to_account_id` 是空）；流水列表的收支合计照常计入损益行（“收入 − 支出 = 现金净增加”恒等式的补口），转账本体仍不计。两处合计的改造都在 Task 3 随迁移落地；TRF-I07、BAL-D01、BAL-D02 在 Task 5 钉行为。
6. 外币消费按实扣进余额：账户合计改用 `coalesce(settled_amount, amount)`，同币种行 `settled_amount` 为空落回 `amount`，老行为不变——改造与上一条的排除一起随 Task 3 的迁移落地（当时还没有行写 `settled_amount` 和损益行，改造无害），BAL-D01 在 Task 5 钉行为。
7. 物理清除不用先删损益行：`fk_transactions_related` 带 `ON DELETE CASCADE`（数据库规范默认不级联、设计写明的例外）；两条清除路径的用例就是 TRF-D03、TRF-D04（要等损益行写得出来才能造数），随 Task 5 落；Task 3 只落外键本身。FX-D04、TRF-D01，Task 3；TRF-D03、TRF-D04，Task 5。
8. 金额按币种的小数位输出之后，老用例断言的数要跟着改：交易和账户响应的金额字符串从带列的 4 位（`"1000.0000"`）变成按币种位（`"1000.00"`、日元 `"1000"`）——F-002 遗留第 4 条的兑现。受影响的既有断言在引入输出的那个任务里一并改（交易侧 Task 4、账户侧 Task 7），改的是旧断言的数、不是旧用例的编号。
9. `TransactionsMigrationTest` 钉死 `member_profile_id` 是最后一列（F-004 遗留第 11 条）：V0018 加列当天就红；照它自己写明的口径改写成“列清单包含 F-002 以来的全部列名”一类不易再破的写法，并把 F-004 遗留清单标注（随 Task 15 的文档同步）。Task 3。
10. 手续费的差额先舍再比：折算值按账户币种的小数位 `HALF_UP` 舍入之后再和实扣比，差额 ≤ 0 时带了 `recordFee` 是 `VALIDATION_FAILED`；手续费是独立的一笔（不写 `related_transaction_id`），响应多可空的 `feeTransactionId`，幂等重放两行的标识都不变、删除原交易不带动它。FX-U05、FX-I04、FX-I05、FX-I15，Task 4。
11. 同币种的汇率查询不查表（`rateToBase`、`rate` 的同币种分支零查询，`exchange_rates` 里也不会有（币种，币种）的行）；汇率接口取不到返回 200 和 `basis: "NONE"`，不是 404——取不到是表单的正常分支。CUR-U02、CUR-U04，Task 2；CUR-I06，Task 7。
12. 折算的显示口径（设计 1.4.4、2.5 节）：`unconvertedAccountNames` 按账户列表的次序；`baseBalanceAsOf` 在账户币种等于本位币时是请求当天，页面上只在账户币种不是本位币时显示折算日期。BAL-I01、BAL-I02，Task 7；WEB-U65，Task 12。
13. `enabledCurrencies` 的输出排序钉死为代码字典序（现在是 `LinkedHashSet` 的插入序，顺手钉死）。SET-I06，Task 6。
14. 家庭改名联动家庭账本的名称：`FamilyService.update` 在家庭保存之后调 `renameFamilyLedger`（家庭行锁之后、账本行 `FOR UPDATE`）；个人账本不开放改名（固定“我的账本”）；设置页不提供改名称、图标的入口。SET-U06、SET-I11，Task 6；WEB-U48，Task 13。
15. 启用新币种当场补拉（事务外、尽力而为，失败只记日志）；停用再重新启用后汇率数据补上。CUR-I09，Task 7。
16. 老的端到端预算注释六处（两个配置文件加四个 spec 文件头）一起改：`ci.yml`、`playwright.config.ts`、`auth.spec.ts`、`accounts.spec.ts`、`categories-and-search.spec.ts`、`family.spec.ts` 的文件头——漏一处，下一轮改预算的人就对不上账。E2E-21 到 E2E-23，Task 14。
17. `FamilyEndpointsIntegrationTest` 的 FAM-I17（`updateChangesFamilyButNotLedgerName`）现有断言是“家庭改名后家庭账本的名称不变”，家庭改名联动落地之后必红：断言改成随家庭改名（`GET /ledgers/{P}` 的 `name` 是新名称），方法名和 `@DisplayName` 一并改；features/F-004-family/test-cases/家庭.md 里 FAM-I17 那一行标注“随 F-005 改为联动”（用例 README 第 3 章已列这条）。SET-I11、FAM-I17，Task 6。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | `currency` 的领域基础：汇率聚合、折算的数学、两张迁移、币种的映射 | `services/api` | `feature/f-005-multi-currency` | 助手 | 未开始 |
| 2 | 汇率的端口、出网网关与替身、按日期取汇率、每日任务 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | 交易的多币种列、`Money` 的收口、校验按币种、账户金额按币种核 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | 记外币的账：编排、手续费、编辑与删除 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 跨币种转账与汇兑损益 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 账本设置：迁移 V0020、审计的动作和正文、聚合的规则与异常、账本行的排它锁、编排与接口、改名联动 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 币种清单与汇率查询的接口、余额与合计的折算、账户金额按币种输出 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 接口服务的收尾：契约清单、全量检查 | `services/api` | 同上 | 助手 | 未开始 |
| 9 | 前端的底子：生成的类型、金额的规则工厂、显示与输入按币种、账户表单 | `apps/web` | 同上 | 助手 | 未开始 |
| 10 | 记一笔和编辑：币种、汇率、实际扣款金额、手续费 | `apps/web` | 同上 | 助手 | 未开始 |
| 11 | 转账表单的跨币种 | `apps/web` | 同上 | 助手 | 未开始 |
| 12 | 流水列表、详情、首页的折算显示与合计 | `apps/web` | 同上 | 助手 | 未开始 |
| 13 | 账本设置页和导航 | `apps/web` | 同上 | 助手 | 未开始 |
| 14 | 端到端三条；持续集成的替身与注册限流 | `apps/web` | 同上 | 助手 | 未开始 |
| 15 | 文档同步 | 文档 | 同上 | 助手 | 未开始 |
| 16 | 收尾：整条分支的评审、执行记录、测试与验收、PR | 全部 | 同上 | 助手 | 未开始 |

下面的路径省略前缀：接口服务是 `services/api/src/main/java/io/github/cwowhappy/familyfinance/`（测试把 `main` 换成 `test`），前端是 `apps/web/src/`。接口服务的验证命令里，`check` 之前先导出 Docker 的两个环境变量（值在 F-001 计划第 1 节）；同一个工作树同一时间只跑一个 Gradle 进程；输出写进文件再看，不用管道；独立重跑全量用 `cleanTest`，看结果文件的时间戳确认测试真的执行了。

和粗想次序的四处不同，理由：`Money` 的修改从第 ① 步挪到 Task 3——`Transaction.applyAmount` 引用 `Money.CONVERTED_SCALE`，先删常量会把 `bookkeeping` 的编译弄断，折算位数按币种传入本来就要和 `applyAmount` 的分支一起改；种子迁移 V0017 放在 Task 1——后面任务的夹具要建启用外币的账本和外币账户（`ledger_currencies`、`accounts` 的币种外键都指向字典），没有 31 行种子造不出来；响应金额按币种的小数位输出拆成两半——交易侧随 Task 4、账户侧随 Task 7，因为两边用例的断言各自压在各自任务的输出上，BAL-I05 也跟着拆成两步：422 的三个分支在 Task 3、201 的两个分支随 Task 7（用例仍是一条，分两步变绿）；余额合计的排除与实扣（`sumByAccountSide`、`coalesce`）从第 ⑦ 步提前到 Task 3、和 `transactions` 的新列与 `FX_GAIN_LOSS` 取值同一个迁移落地——Task 3 时还没有行写 `settled_amount` 和损益行，改造无害，Task 5 的 BAL-D01、BAL-D02 要等转账和损益行写出来，在那儿钉行为。

原 Task 6（底子）与 Task 7（编排与接口）合并成现在的 Task 6：两边去掉更换本位币的重算和账本行的共享锁之后，合并起来是 21 条用例（单元 3、数据层 3 加 CUR-D01、接口 13、并发 1——聚合 `changeSettings` 的三条单元用例 SET-U01 到 SET-U03 随 V0018 挪到了 Task 3），集成用例 14 条；各任务的集成用例数都不到 40 条的上限，最多的是 Task 4 的 16 条；重算这个最重、最容易返工的部分已经不在，剩下的迁移、改名的聚合规则、锁、编排、接口都在 `ledger` 一个模块里（`bookkeeping`、`family`、`account` 只有一两处小改动），一处返工不再拖住两个任务；聚合的 `changeSettings` 在 Task 3 先落地，接口、排它锁、编排、审计、`rename` 仍在本任务，没有任务要用到后面任务才产出的东西。

## 4. 接口服务

### Task 1：`currency` 的领域基础：汇率聚合、折算的数学、两张迁移、币种的映射

- **改哪些文件**：
  - 新建 `currency/domain/ExchangeRate.java`（聚合根，表 `exchange_rates`；源币种、目标币种、汇率日期、汇率值、来源、创建时间、修改时间；类注释写明方向语义“1 单位源币种等于 `rate` 单位目标币种”和“只存自动来源的行”）、`currency/domain/ExchangeRateRepository.java`
  - 新建 `currency/infrastructure/persistence/JpaExchangeRates.java`、`ExchangeRateRepositoryImpl.java`（`upsert` 用原生 `INSERT … ON CONFLICT … DO UPDATE`，`updated_at` 刷新）
  - 新建 `currency/domain/service/ExchangeRateMath.java`（纯函数：交叉相除与写入前的舍入，装配照 `TransactionPolicyDomainService` 的先例）
  - 修改 `currency/domain/Currency.java`（补 `numericCode`、`symbol` 的映射，类注释的“随 F-005 再加”兑现）、`currency/domain/CurrencyRepository.java` 与实现（加 `findAll`，按代码字典序）、`currency/application/CurrencyQueryService.java`（加 `listAll`）；新建 `currency/application/dto/CurrencyResponse.java`（`code`、`name`、`numericCode`、`decimals`、`symbol` 可空；控制器在 Task 7）
  - 新建 `src/main/resources/db/migration/V0016__create_exchange_rates.sql`（DDL 照设计 3.2 节：`ux_exchange_rates_pair_date`、两条币种外键、`ck_exchange_rates_rate` 只留 `rate > 0`、`ck_exchange_rates_source` 只认 `'AUTO'`、`ix_exchange_rates_target_currency`；文件头注释照 `V0010` 的写法写明属于 F-005）
  - 新建 `src/main/resources/db/migration/V0017__seed_currencies.sql`（31 行清单照设计 3.2 节的表，`INSERT … ON CONFLICT (code) DO NOTHING`；CNY 靠冲突跳过，实际新增 30 行）
  - 修改 `schema/SchemaMatchesDesignMigrationTest.java`（`BUSINESS_TABLES`、`TABLE_LIST` 从 17 张到 18 张——`exchange_rates` 按迁移建表的顺序排在清单末尾（V0016 是最新的建表迁移），与设计 3.3 节一致；`EXPECTED_FOREIGN_KEYS` 加 `fk_exchange_rates_source_currency`、`fk_exchange_rates_target_currency`；类注释“十七张”改“十八张”）、`src/test/resources/schema/expected-columns.csv`（`exchange_rates` 的 8 行）、`expected-indexes.csv`（`ux_exchange_rates_pair_date`、`ix_exchange_rates_target_currency`）
  - 测试：新建 `currency/domain/service/ExchangeRateMathTest.java`、`currency/infrastructure/persistence/ExchangeRatesMigrationTest.java`（照 `LedgersMigrationTest` 的写法）
- **用到的接口**：`CurrencyQueryService.decimalsOf`（现状不动）、V0005 的种子写法（`ON CONFLICT DO NOTHING`）、迁移测试的先例。
- **产出的接口**：

```java
// currency.domain
public interface ExchangeRateRepository {
  /** 按币种对取不晚于 date 的最新一条；一条都没有返回空。 */
  Optional<ExchangeRate> findLatestAtOrBefore(String source, String target, LocalDate date);
  /** 每日任务和补拉写数据：同键（源、目标、日期）覆盖，updated_at 刷新。 */
  void upsert(ExchangeRate rate);
}

// currency.domain.service（纯函数，不在领域层加 Spring 注解）
public final class ExchangeRateMath {
  /** 交叉汇率：被除数 ÷ 除数，6 位小数 HALF_UP。 */
  public static BigDecimal cross(BigDecimal numerator, BigDecimal denominator);
  /** 写入前的舍入：最多 6 位小数 HALF_UP，只去尾不动有效数字——“最多 6 位小数”唯一的保证层。 */
  public static BigDecimal round(BigDecimal rate);
}

// currency.application（CurrencyQueryService 新增）
public List<CurrencyResponse> listAll();   // 按代码字典序
```

- **要写的测试**：CUR-U01（交叉相除的表驱动）、CUR-U03（写入前的舍入）、CUR-D02（约束逐条违反：非正数、`'MANUAL'`、重复键、字典外的币种）、CUR-D03（31 行种子逐行对设计 3.2 的清单，CNY 不重复插入）、CUR-D04（`upsert` 同键覆盖、新日期新增）、CUR-D05（`findLatestAtOrBefore` 四段：那天、中间、最早、没有）。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.currency.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 认 18 张表；`ArchitectureRules` 对 `currency` 的两条模块规则通过——领域层不依赖 Spring）。
- **步骤**：
  - [ ] 写 `ExchangeRateMathTest`、迁移与约束的测试，跑，确认失败
  - [ ] 写两条迁移；写聚合、仓储、`ExchangeRateMath`；`Currency` 补映射、`findAll`、`listAll`
  - [ ] 更新写死清单的测试（张数、CSV、外键）
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 建汇率表和币种种子的清单并补币种与折算的基础`

### Task 2：汇率的端口、出网网关与替身、按日期取汇率、每日任务

- **改哪些文件**：
  - 新建 `currency/domain/ExchangeRateGateway.java`（接口）、`currency/domain/GatewayRate.java`（网关自己的返回类型：`date`、`base`、`quote`、`rate`）
  - 新建 `currency/infrastructure/client/` 下的 `ExchangeRateGatewayException.java`、`FrankfurterExchangeRateGateway.java`（`RestClient` 调 `GET /v2/rates?from=…&to=…&base=…&quotes=…`，响应是数组、`rate` 是 JSON 数字，反序列化到 `BigDecimal` 走十进制解析）、`FixedExchangeRateGateway.java`（内置人民币基准的固定表，任意币种对按 `表[S] ÷ 表[Q]` 6 位 `HALF_UP` 推，表外的币种对抛网关异常）、`ExchangeRateGatewayProperties.java`（`@ConfigurationProperties("app.exchange")`，照 `RateLimitProperties` 的记录类写法）
  - 新建 `currency/application/ExchangeRateQueryService.java`（`rateToBase`、`rate`，值对象 `ResolvedRate`）、`ExchangeRateRefreshService.java`（区间逐日 `upsert`，值经 `ExchangeRateMath` 舍入）、`ActiveLedgerCurrenciesQuery.java`（端口：`activeSourcesToBases()`）；新建 `ledger/application/ActiveLedgerCurrenciesQueryImpl.java`（只依赖 `LedgerRepository`）
  - 修改 `ledger/domain/LedgerRepository.java` 与实现（加 `findAllActive()`：状态正常的账本，启用的币种跟着回来——端口的实现要用）
  - 新建 `currency/application/ExchangeRateMaintenanceJobs.java`（`@Scheduled(cron = "0 30 8 * * *", zone = "Asia/Shanghai")`；`activeSourcesToBases()` → 逐源币种 `refresh(今天 − 3 天, 今天, …)`；单个源币种失败记 WARN、继续下一个；方法不向调度器抛异常；应用启动时不跑）
  - 新建 `config/ExchangeConfig.java`（网关装配、`RestClient.Builder` 连接 3 秒读取 10 秒、`@EnableConfigurationProperties`）
  - 修改 `application.yml`（`app.exchange.provider` 默认 `frankfurter`、`app.exchange.base-url`、两个超时的键）、`application-test.yml`（`app.exchange.provider: fixed`——`@IntegrationTest` 自带 `@ActiveProfiles("test")`，集成测试加载的就是它，`fixed` 在这里设一次即可）、`deploy/compose.yaml`（`api.environment` 加 `APP_EXCHANGE_PROVIDER` 的透传一行，默认 `frankfurter`）
- **用到的接口**：`ExchangeRateRepository`、`ExchangeRateMath`（Task 1）、`LedgerRepository` 现有的查询写法。
- **产出的接口**：

```java
// currency.domain
public interface ExchangeRateGateway {
  /** 取一个区间内 base→quotes 的每日汇率，按日期升序；外部格式不进领域模型。 */
  List<GatewayRate> fetch(LocalDate from, LocalDate to, String base, Collection<String> quotes);
}

// currency.application
/** 币种到本位币：同币种直接返回 1、asOfDate 是请求日期（不查表）；否则有那天的用那天的、
 *  没有且不早于最新用最新的、更早的返回空。 */
public Optional<ResolvedRate> rateToBase(String currency, String base, LocalDate date);
/** 任意两币种：相同是 1；否则经本位币推导（交叉），任一腿取不到整体取不到。 */
public Optional<ResolvedRate> rate(String source, String target, String base, LocalDate date);
/** 取一个区间并逐日写入。 */
public void refresh(LocalDate from, LocalDate to, String base, Collection<String> quotes);

/** 各状态正常账本启用的币种（不含该账本的本位币）到要为它取数的本位币集合。 */
public interface ActiveLedgerCurrenciesQuery { Map<String, Set<String>> activeSourcesToBases(); }
```

- **要写的测试**：CUR-U02（交叉与任一腿取不到、同币种零查询）、CUR-U04（同币种分支）、CUR-U05（三段规则四种前置）、CUR-U06（区间逐日 `upsert`、同键覆盖）、CUR-U07（单源失败记 WARN 继续、不抛）、CUR-U08（反射读 `@Scheduled` 的 `cron` 和 `zone`、没有任何启动钩子）、CUR-U09（按端口返回的币种对逐个调 `refresh`，区间是今天 − 3 到今天）、CUR-U10（`MockRestServiceServer`：数组响应、`rate` 是 `BigDecimal("7.2")`、多天升序）、CUR-U11（超时、500、正文不是数组同一个网关异常）、CUR-U12（`fixed` 表：任何日期同一个值、表外抛）。
- **怎么验证**：`./gradlew test --tests '*currency*' --tests '*ledger*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过；任意一个既有集成测试起得来（`application-test.yml` 的 `fixed` 生效，Task 3 起的集成用例靠它不碰真实服务）。
- **步骤**：
  - [ ] 写查询、刷新、任务编排和网关的测试，跑，确认失败
  - [ ] 写网关的两个实现、属性类、`ExchangeConfig`；写查询与刷新服务、端口与实现、每日任务
  - [ ] 改 `application.yml`、`application-test.yml`、`deploy/compose.yaml`
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加按日期取汇率的查询、出网网关和每日更新的任务`

### Task 3：交易的多币种列、`Money` 的收口、校验按币种、账户金额按币种核

- **改哪些文件**：
  - 新建 `src/main/resources/db/migration/V0018__extend_transactions_for_multi_currency.sql`（加 8 列；既有转账行回填两腿；`fk_transactions_to_currency_code`、`fk_transactions_related` 复合外键带 `ON DELETE CASCADE`；重建 `ck_transactions_source` 加 `FX_GAIN_LOSS`；扩展 `ck_transactions_by_type`（转账行五列全非空、收入支出行全空、损益行必有 `related_transaction_id` 且无实扣、其余行必无——正式文本以实现为准，逐条对应设计 1.4.1 节的表）；新增 `ck_transactions_amounts`、`ck_transactions_exchange_rate_source`；两条新索引）
  - 修改 `bookkeeping/domain/Transaction.java`（8 个新字段的映射；`record`、`transfer`、`change` 按设计 1.4.1 节扩签名，新参数可空、原样保存；新增工厂 `recordExchangeGainLoss`，只有它和 `change` 允许写 `relatedTransactionId`；`applyAmount` 分支：有 `settledAmount` 按实扣算、转账两腿各算进 `to_base_amount`、其余照旧；折算的小数位从写死两位改成调用方按币种传入）、`bookkeeping/domain/TransactionSource.java`（加 `FX_GAIN_LOSS`）
  - 修改 `shared/domain/model/Money.java`（删 `CONVERTED_SCALE` 与 `convert`，只剩 `multiply`；“汇率必须为正”的检查挪到网关和请求校验）、`shared/domain/model/MoneyTest.java`（`convert` 的两个用例随删，`multiply` 的用例保留并补 0 位、3 位的参数行）
  - 修改 `ledger/domain/Ledger.java`（加聚合的 `changeSettings(Set<String> enabledCurrencies, Instant now)`——随 V0018 让聚合先能改启用清单：`EnabledCurrency` 按传入集合增删（`orphanRemoval = true` 已在聚合上），类型、名称、图标、归属、本位币不改；本位币不在传入集合里抛 `LedgerSettingsException` 挂 `SET_BASE_CURRENCY_NOT_ENABLED`——判定按现有私有方法 `checkBaseCurrencyIsEnabled` 的口径、不复用它本身（它抛的 `IllegalArgumentException` 会被 `GlobalExceptionHandler` 兜成 500，设计 1.3 节）；字典的核对（`SET_CURRENCY_NOT_FOUND`）、排它锁、编排、审计、`rename` 仍在 Task 6）、新建 `ledger/domain/exception/SetErrorCode.java`（`SET_CURRENCY_NOT_FOUND`、`SET_CURRENCY_IN_USE`、`SET_BASE_CURRENCY_NOT_ENABLED` 三个取值）、`ledger/domain/exception/LedgerSettingsException.java`（继承 `DomainException`、构造带 `SetErrorCode`——照 `FamilyException` 一个聚合一个异常类的写法，设计 1.8 节）
  - 修改 `bookkeeping/domain/service/TransactionPolicyDomainService.java`（`checkAmountScale` 改造：收入支出按交易币种核 `amount`，`settledAmount` 非空再按账户币种核它；“交易币种必须等于账户币种”的限制去掉；编辑路径过同一道）、`bookkeeping/application/TransactionService.java`（调 `record`、`transfer`、`change` 的地方传新参数——本任务先传同币种等价的值（来源 `AUTO`、汇率 1），行为不变；取数与手续费在 Task 4、5）、`bookkeeping/application/AccountService.java`（`create`、`update` 的编排加 `scale ≤ decimalsOf(账户币种)` 的检查）、`bookkeeping/domain/exception/FundAccountErrorCode.java`（加 `ACT_AMOUNT_SCALE_EXCEEDED`）
  - 修改 `bookkeeping/infrastructure/persistence/TransactionRepositoryImpl.java`（`summarizeByAccount` 的两处改造随本迁移同任务落地：`sumByAccountSide` 加排除 `FX_GAIN_LOSS`、合计金额列改 `coalesce(settled_amount, amount)`——本任务还没有行写 `settled_amount`、也没有损益行，改造对既有用例无害）、`JpaTransactions.java`
  - 修改 `bookkeeping/TransactionsMigrationTest.java`（“最后一列”的断言改写成“列清单包含 F-002 以来的全部列名”一类不易再破的写法）、`schema/SchemaMatchesDesignMigrationTest.java`（`EXPECTED_FOREIGN_KEYS` 加 `fk_transactions_to_currency_code`、`fk_transactions_related`）、`expected-columns.csv`（`transactions` 的 8 个新列）、`expected-indexes.csv`（`ix_transactions_related_transaction_id`、`ix_transactions_to_currency_code`）；`Transaction` 三个工厂的其余调用处照 grep 的结果改（`TransactionTest`、`TransactionsBulkUpdateTest`、`support/TestAccounts` 等，以 grep 为准）
  - 测试：修改 `bookkeeping/domain/TransactionTest.java`、`bookkeeping/domain/service/TransactionPolicyDomainServiceTest.java`、`ledger/domain/LedgerTest.java`（SET-U01 到 SET-U03 的聚合规则）；新建 `bookkeeping/TransactionsMultiCurrencyMigrationTest.java`（FX-D、FX-D05、TRF-D 系列放这里，不动 F-002 的大文件）
  - 新建测试夹具 `support/TestLedgers.java`（名字执行时定）：`enableCurrencies(UUID ledgerId, String... codes)`——经 `LedgerRepository` 读出账本聚合、调聚合的 `changeSettings`、`save` 回去，不走接口（账本设置的接口到 Task 6 才有）；Task 3 到 5 里需要启用外币的集成用例（BAL-I05 的 422 分支、FX-I02 起、TRF-I02 起）在前置条件里用它造账本，传入的清单里要有账本的本位币（聚合拦缺本位币的清单）
- **用到的接口**：`Transaction` 三个工厂现在的参数表、`Money.multiply`、`CurrencyQueryService.decimalsOf`。
- **产出的接口**：

```java
// bookkeeping.domain（新签名照设计 1.4.1 节的表）
public static Transaction record(UUID id, UUID ledgerId, TransactionType type, Money amount,
    BigDecimal exchangeRate, TransactionSource exchangeRateSource, Money settledAmount,
    LocalDate transactionDate, UUID accountId, UUID categoryId, boolean categoryIsPrincipalFlow,
    UUID memberProfileId, String note, UUID createdBy, Instant now);
public static Transaction transfer(UUID id, UUID ledgerId, Money amount, BigDecimal exchangeRate,
    BigDecimal conversionRate, TransactionSource exchangeRateSource, String toCurrency,
    Money toAmount, BigDecimal toExchangeRate, LocalDate transactionDate, UUID fromAccountId,
    UUID toAccountId, UUID memberProfileId, String note, UUID createdBy, Instant now);
/** 汇兑损益行：币种固定账本本位币、汇率 1、来源 FX_GAIN_LOSS、分类传入。 */
public static Transaction recordExchangeGainLoss(UUID id, UUID ledgerId, TransactionType type,
    Money amount, UUID categoryId, UUID accountId, UUID relatedTransactionId,
    UUID memberProfileId, Instant now);
```

```java
// ledger.domain（聚合先能改启用清单，随 V0018 落地；字典的核对、排它锁、编排、审计、rename 仍在 Task 6）
public void changeSettings(Set<String> enabledCurrencies, Instant now);

// ledger.domain.exception（设计 1.8 节）
public enum SetErrorCode { SET_CURRENCY_NOT_FOUND, SET_CURRENCY_IN_USE, SET_BASE_CURRENCY_NOT_ENABLED }
public class LedgerSettingsException extends DomainException { … }   // 构造带 SetErrorCode
```

- **要写的测试**：FX-U01（实扣非空时 `base_amount = settled × 账户币种→本位币`、来源原样保存）、FX-U02（`applyAmount` 的分支表驱动）、FX-U03（改造后的 `checkAmountScale` 表驱动，含编辑路径）、FX-U04（`Money.multiply` 按传入小数位 `HALF_UP`）、SET-U01 到 SET-U03（聚合的 `changeSettings`：保存启用的集合、类型名称图标归属本位币不改；启用清单缺本位币、空清单、停用本位币都抛 `SET_BASE_CURRENCY_NOT_ENABLED`）、FX-D01（V0018 的回填）、FX-D02（来源约束的十个取值）、FX-D03（金额与来源的 `CHECK`）、FX-D04（物理删除转账连带损益行）、FX-D05（`by_type` 扩展的四行）、TRF-D01（复合外键把关联圈在本账本）、TRF-D02（两条新索引）、BAL-I05 的 422 分支（账户期初与额度按账户币种核：`ACT_AMOUNT_SCALE_EXCEEDED` 的三个分支——美元期初 4 位、日元期初 1 位、美元额度 3 位；201 的两个放行分支随 Task 7 的按币种输出落，这条用例分两步变绿）；既有 F-002、F-003 的交易、账户用例全部照旧通过。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*' --tests '*MoneyTest*' --tests '*LedgerTest*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写迁移与约束的测试和领域的单元测试，跑，确认失败
  - [ ] 写 V0018；改 `Transaction`、`TransactionSource`、`Money`、`checkAmountScale`、`AccountService` 的校验、`summarizeByAccount` 的两处改造；加聚合的 `changeSettings` 与 `SetErrorCode`、`LedgerSettingsException`，写夹具 `TestLedgers`
  - [ ] 改三个工厂的调用处、`TransactionsMigrationTest` 和写死清单
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加上交易的多币种列并按币种核金额的小数位`

### Task 4：记外币的账：编排、手续费、编辑与删除

- **改哪些文件**：
  - 修改 `bookkeeping/application/TransactionService.java`：记一笔的币种缺省账户币种、必须等于账户币种或为本账本启用的币种；外币消费按交易日期取“原币→账户币种”的自动汇率（两币种都不是本位币走交叉），取不到且用户没给手动是 `TXN_EXCHANGE_RATE_REQUIRED`；实扣必填（缺了 `REQUIRED`）；`base_amount = settled × rate(账户币种→本位币)`（账户币种就是本位币时汇率 1、不查表）；账户币种不是本位币且交易币种与账户相同时不认手动汇率（`UNEXPECTED`）、按自动折算、取不到不能保存；差额先舍再比、`recordFee = true` 且差额大于 0 时同一个事务里代建手续费（分类“手续费”经 Task 4 新建的 `PresetCategoryLocator` 找——设计 1.4.2 节“系统代建的行怎么找分类”）、差额 ≤ 0 带 `recordFee` 是 `VALIDATION_FAILED` 明细 `recordFee`；编辑：请求带 `exchangeRate` 按手动（来源 `MANUAL`）、带 `restoreAutoRate = true` 换回交易日期的自动汇率并实扣回默认、什么都不带保持原来源（自动按新日期重取、手动只重算折算）；响应金额按各自币种的小数位 `setScale(HALF_UP)` 输出、汇率字段削列补的尾零）、`bookkeeping/domain/exception/TransactionErrorCode.java`（加 `TXN_EXCHANGE_RATE_REQUIRED`、`TXN_FX_NOT_EDITABLE`、`TXN_EXCHANGE_RATE_INVALID`——领域兜底，接口层 `@Digits` 先拦）
  - 修改 `bookkeeping/application/dto/RecordTransactionRequest.java`（加 `currency`、`exchangeRate`（`@Digits(fraction = 6)`）、`settledAmount`、`recordFee`、`restoreAutoRate`，全可空；可选布尔用包装 `Boolean`）、`TransactionResponse.java`（加 `settledAmount`、`exchangeRateSource`、`feeTransactionId` 可空；金额字段组装层按币种位输出）
  - 新建 `src/main/resources/db/migration/V0019__link_categories_to_templates.sql`（`categories` 加 `template_id uuid NULL`、外键 `fk_categories_template` 到 `category_templates`，按 `(type, name)` 回填已有的行——设计 1.4.2 节、决策 18）；修改 `bookkeeping/domain/Category.java`（`templateId` 的映射，`copyOfTemplate` 写入）、`CategoryTemplateView.java`（加 `id`）和它的仓储映射、`bookkeeping/domain/CategoryRepository.java` 与实现（按 `templateId` 找、按 `(type, name)` 找、补建时照 `Category.copyOfTemplate` 建一级分类）；新建 `bookkeeping/application/PresetCategoryLocator.java`（先按 `template_id`、再按 `(type, name)`、都没有就在调用方的事务里补建；隐藏的照用——三个预置行的标识写死在这个类里，V0007 的 `00000000-…` 固定值，执行时对着迁移核）；修改 `schema/SchemaMatchesDesignMigrationTest.java`、`expected-columns.csv`（`categories.template_id`）、`expected-indexes.csv` 不变、`EXPECTED_FOREIGN_KEYS` 加 `fk_categories_template`
  - 修改受输出影响的既有断言（`AccountEndpointsIntegrationTest`、`TransactionEndpointsIntegrationTest`、`TransactionSearchIntegrationTest` 里金额字符串的数，以跑红的为准改——重点关注的第 8 条）
  - 修改 `services/api/openapi.json`（重新导出）、`shared/api/OpenApiContractTest.java`（端点数不变，字段变了，可空规则照旧）
  - 测试：修改 `bookkeeping/application/TransactionServiceTest.java`、`TransactionPolicyDomainServiceTest.java`；新建 `bookkeeping/TransactionForeignCurrencyIntegrationTest.java`（FX-I 系列单独放，照 F-004 `TransactionMemberProfileIntegrationTest` 的做法）
- **用到的接口**：`ExchangeRateQueryService.rate`、`rateToBase`（Task 2）、`CurrencyQueryService.decimalsOf`、`Money.multiply`、`Transaction.record`/`change`（Task 3）、`support/TestLedgers.enableCurrencies`（Task 3 的夹具，FX-I02 起在前置条件里造启用外币的账本）、`IdempotencyGateway` 与 `MemberProfileAccess`（照旧）。
- **产出的接口**：请求与响应的新字段照设计 2.4 节的表；错误码三个（`TXN_`）。
- **要写的测试**：FX-U05（差额先舍再比的表驱动）、FX-U06（编辑的汇率语义四种）、FX-I01 到 FX-I13、FX-I15、FX-I16（FX-I14 在 Task 5；FX-I15：手续费两行的幂等——两次响应逐字段相同、`feeTransactionId` 非空、库里只有两行；FX-I16：手续费分类改了名、隐藏、被合并之后勾选手续费照样落得下——按 `template_id` 找到改了名的、隐藏的照用、被合并的补建）、FX-D06（V0019：已有的分类按 `(type, name)` 回填了 `template_id`，改过名的留空；新建账本复制时写入；外键生效）；F-002、F-003 的交易用例照旧通过（断言的金额字符串按新输出修正）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过；`git diff services/api/openapi.json` 里只有请求响应的新字段。
- **步骤**：
  - [ ] 写 FX-U 与 FX-I 的测试，跑，确认失败（字段不存在、错误码不存在）
  - [ ] 写 V0019、`Category` 的 `templateId`、`PresetCategoryLocator`；改请求响应 DTO；写 `TransactionService` 的记一笔与编辑编排（取汇率、实扣、手续费、恢复自动）
  - [ ] 修既有断言的金额字符串；重新导出 `openapi.json`，核 diff
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 支持记外币的账：按日期的汇率、实际扣款金额和手续费`

### Task 5：跨币种转账与汇兑损益

- **改哪些文件**：
  - 新建 `bookkeeping/domain/service/FxSettlementDomainService.java`（纯函数：差额与目标状态）
  - 修改 `bookkeeping/application/TransactionService.java`：转账分支——`conversionRate` 与 `toAmount` 至少给一个，都给以转入金额为准并反算汇率（6 位 `HALF_UP`、来源 `MANUAL`），都不给用当日自动交叉汇率（`AUTO`），取不到且没给是 `TXN_EXCHANGE_RATE_REQUIRED`；同币种转账带这些字段是 `UNEXPECTED`、两腿按同币种补全；两腿本位币金额各按自己币种到本位币的汇率算、各按本位币的小数位舍入；保存转账行之后同一事务里调 `FxSettlementDomainService` 落损益行（没有而差额不是 0 就建、有且同向就改、方向变了换类型和分类、差额变 0 就逻辑删）；编辑跨币种转账整行重算、损益联动；删除转账同一事务里逻辑删损益（GR-20）；`change`、`delete` 对 `source = FX_GAIN_LOSS` 的行抛 `TXN_FX_NOT_EDITABLE`；收入支出行带 `toAmount` 是 `UNEXPECTED`；修改 `bookkeeping/application/dto/RecordTransactionRequest.java`（加 `toAmount`）、`TransactionResponse.java`（加 `toCurrency`、`toAmount`、`toBaseAmount`、`conversionRate`、`relatedTransactionId`）
  - 修改 `services/api/openapi.json`（重新导出）、`shared/api/OpenApiContractTest.java`（端点数不变）
  - 测试：新建 `bookkeeping/domain/service/FxSettlementDomainServiceTest.java`；转账的集成用例放 Task 4 新建的文件或单独的 `bookkeeping/TransferCrossCurrencyIntegrationTest.java`
- **用到的接口**：`Transaction.transfer`、`recordExchangeGainLoss`（Task 3）、`ExchangeRateQueryService.rate`（Task 2）、`PresetCategoryLocator`（Task 4）找“汇兑收益”“汇兑损失”（设计 1.4.2 节）、`support/TestLedgers.enableCurrencies`（Task 3 的夹具，TRF-I02 起在前置条件里造启用外币的账本）。
- **产出的接口**：

```java
// bookkeeping.domain.service（纯函数）
/** 差额 = 转入腿本位币金额 − 转出腿本位币金额；给出类型（收入/支出/不生成）、分类与绝对值。 */
public static Optional<FxSettlement> settle(Money toLegBase, Money fromLegBase);
```

- **要写的测试**：TRF-U01 到 TRF-U03（差额三态、两腿补全与舍入、反算）、FX-I14（字段集）、TRF-I01 到 TRF-I12（TRF-I12：汇兑收益分类被合并之后跨币种转账照样存得下、补建一个“汇兑收益”）、TRF-D03（按批清除删到转账行时损益行连带删掉、不报外键违规）、TRF-D04（解散清账时转账行和损益行同批删干净）、BAL-D01（损益不进余额、外币消费按实扣）、BAL-D02（收支合计含损益、转账不计）、BAL-I03（流水列表的合计口径）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`FxSettlementDomainService` 是纯函数，分支覆盖率不低于 90%）。
- **步骤**：
  - [ ] 写 TRF-U、TRF-I、BAL-D、BAL-I03 的测试，跑，确认失败
  - [ ] 写 `FxSettlementDomainService`；改转账分支的编排、损益联动（余额合计的两处改造已在 Task 3 落地）
  - [ ] 重新导出 `openapi.json`，核 diff
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 支持跨币种转账并把汇兑损益记成真实的流水`

### Task 6：账本设置：迁移 V0020、审计的动作和正文、聚合的规则与异常、账本行的排它锁、编排与接口、改名联动

- **改哪些文件**：
  - 新建 `src/main/resources/db/migration/V0020__widen_audit_actions_for_ledger.sql`（放宽 `ck_audit_logs_action` 到 11 个取值，照 V0015 的写法；同一条迁移给 `audit_logs` 加 `detail text NULL`，文件头注释写明这两件事）
  - 修改 `account/domain/AuditAction.java`（加 `LEDGER_SETTINGS_CHANGED`）、`account/domain/AuditLog.java`（`detail` 的映射）、`account/application/AuditLogService.java`（加 `recordLedgerSettingsChanged`，`detail` 的正文是 `before`/`after` 两块、只带改前改后启用的币种、清单按字典序——设计 5.6 节）
  - 修改 `ledger/domain/Ledger.java`：`rename(String name, Instant now)`——名称非空、不超过 20 个字（列 `varchar(20)`，V0006）；`rename` 只服务于家庭改名这条路径，个人账本不开放（应用服务拦）——聚合的 `changeSettings` 与 `SetErrorCode`、`LedgerSettingsException` 已随 V0018 在 Task 3 落地。修改 `ledger/domain/LedgerPermission.java`（`MANAGE_LEDGER_SETTINGS` 的注释随设置范围收窄改成“修改账本设置：启用的币种”）
  - 修改 `ledger/domain/LedgerRepository.java` 与实现、`JpaLedgers`（加 `findForUpdate`（`PESSIMISTIC_WRITE`，照 `FamilyRepository.findForUpdate` 的写法）——排它锁只这一种，设计 1.6 节：交易、账户的写路径不加账本行的锁，共享锁随决策 08 的作废撤掉）
  - 新建 `ledger/application/LedgerSettingsService.java`（编排照设计 1.3 节的四步：`requireManageLedgerSettings` → 调端口 `CurrencyUsageQuery` 核对要停用的币种（在用的抛 `SET_CURRENCY_IN_USE`、明细带账户名）→ 事务内 `findForUpdate` 锁账本的行、聚合 `changeSettings`（Task 3）、保存、审计 `LEDGER_SETTINGS_CHANGED` → 事务提交后补拉这次新启用的币种对本位币的汇率（`refresh`），失败只记日志；字典里核不到的币种抛 `SET_CURRENCY_NOT_FOUND`）、`ledger/application/dto/ChangeLedgerSettingsRequest.java`（只有 `enabledCurrencies`，整体替换——请求体没有本位币、名称、图标的字段）
  - 新建端口 `ledger/application/CurrencyUsageQuery.java`、实现 `bookkeeping/application/CurrencyUsageQueryImpl.java`（用 `AccountRepository.findAllByLedgerId` 查账户在用币种，含已归档，返回账户名——设计 1.7 节）
  - 修改 `ledger/application/LedgerAccessService.java`（加 `requireManageLedgerSettings`，照 `requireManageAccount` 的写法）
  - 新建 `ledger/api/LedgerSettingsController.java`（`PUT /api/v1/ledgers/{ledgerId}/settings`，写接口不要求幂等键、不限流——第 1 节“接口边缘”）；`LedgerResponse` 的 `enabledCurrencies` 输出排序钉死为代码字典序（现在是 `LinkedHashSet` 的插入序，设计 2.5 节）
  - 修改 `ledger/application/LedgerService.java`（加 `renameFamilyLedger`：`findByFamilyId` → `findForUpdate` → `rename` → 保存——排它锁在家庭行之后，设计 1.6 节）、`family/application/FamilyService.java`（`update` 编排在家庭保存之后调它）
  - 修改 `schema/SchemaMatchesDesignMigrationTest.java`、`expected-columns.csv`（`audit_logs.detail`）、`account/AuditActionsMigrationTest.java`（`LEGAL_ACTIONS` 十一个）
  - 测试：修改 `ledger/domain/LedgerTest.java`（SET-U04 的改名规则）、`ledger/application/LedgerServiceTest.java`（SET-U06 的改名服务）；新建 `ledger/application/LedgerSettingsServiceTest.java`（SET-U05）、`ledger/LedgerSettingsEndpointsIntegrationTest.java`（SET-I01 到 SET-I13、SET-C01——并发的写法照 `RegistrationIntegrationTest` 的 `ExecutorService` 加 `CyclicBarrier`，或照 `AccountEndpointsIntegrationTest` 的 `CountDownLatch`）、`ledger/infrastructure/persistence/LedgerSettingsPersistenceTest.java`（SET-D02、SET-D03——照 `FamilyLockingTest` 直接造行、经聚合与仓储操作、断库的落法）；修改 `family/FamilyEndpointsIntegrationTest.java`（SET-I11 的改名联动，含 FAM-I17 `updateChangesFamilyButNotLedgerName` 旧断言的翻转：断言改成随家庭改名（`GET /ledgers/{P}` 的 `name` 是新名称），方法名和 `@DisplayName` 一并改；features/F-004-family/test-cases/家庭.md 里 FAM-I17 那一行标注“随 F-005 改为联动”）
- **用到的接口**：`FamilyRepository.findForUpdate` 的锁写法、V0015 放宽约束的写法、`AuditLogService` 现有方法与 `AuditAction` 的形状、`Ledger` 的聚合（`changeSettings`、`SetErrorCode`、`LedgerSettingsException`——Task 3 产出；`DEFAULT_NAME`、`EnabledCurrency` 的 `orphanRemoval`）、`LedgerAccessService` 便捷入口的写法、权限矩阵的 `MANAGE_LEDGER_SETTINGS` 行（家庭成员 `false`、个人所有者 `true`）、`AccountRepository.findAllByLedgerId`（含已归档）、`ExchangeRateRefreshService.refresh`（Task 2）、`CurrencyQueryService` 的字典查询（Task 1）、`RegistrationIntegrationTest` 的并发写法。
- **产出的接口**：

```java
// ledger.domain（聚合的 changeSettings 与异常类已在 Task 3 落地）
public void rename(String name, Instant now);
public interface LedgerRepository {
  Optional<Ledger> findForUpdate(UUID id);   // 排它锁：设置与改名（设计 1.6 节只留这一种锁）
}

// ledger.application
public LedgerResponse changeSettings(UUID userId, UUID ledgerId, ChangeLedgerSettingsRequest request);
public void requireManageLedgerSettings(UUID userId, UUID ledgerId);   // LedgerAccessService 新增
public interface CurrencyUsageQuery { List<CurrencyUsage> usagesBy(UUID ledgerId, Collection<String> currencyCodes); }
public void renameFamilyLedger(UUID familyId, String name, Instant now);   // LedgerService 新增

// account.application（AuditLogService 新增，正文只带改前改后启用的币种——设计 5.6 节）
public void recordLedgerSettingsChanged(UUID userId, UUID ledgerId,
    Set<String> enabledCurrenciesBefore, Set<String> enabledCurrenciesAfter, Instant now);
```

- **要写的测试**：SET-U04 到 SET-U06（改名规则：名称非空、不超过 20 个字、修改时间随 `rename` 更新；停用在用被拒带账户名、聚合的 `changeSettings` 没被调；改名服务先锁行再改名、个人账本不开放——聚合 `changeSettings` 的三条规则用例 SET-U01 到 SET-U03 已在 Task 3）、SET-D01（审计约束十一个取值、`detail` 列）、SET-D02（设置与改名的保存读回）、SET-D03（`changeSettings` 对从表 `ledger_currencies` 的往返：停用一个、启用两个再改回来，行不多不丢——F-001 执行记录留下的用例）、SET-I01 到 SET-I13（401、先改密码、跨站、四种非法正文、在用被拒带账户名、立即生效与两本账本互不影响、审计正文、403 矩阵、停用不影响已有交易、类型不改、改名联动、新建账本默认值、请求多带本位币参数被忽略——SET-I13 钉需求第 46 条）、SET-C01（同一账本两次设置改动串行：两次都 200、最终启用清单是后提交的那次、两条审计构成首尾相接的一对——一条的改后等于另一条的改前，按标识或插入次序取回、不依赖时间戳排序；账本行排它锁的用例）；CUR-D01（迁移 1 到 20 全部成功、18 张表——最后一个迁移 V0019 已在 Task 4 落地，全部迁移在本任务收口，用例放 Task 1 建的 `ExchangeRatesMigrationTest`）；PER、FAM 的既有用例照旧（FAM-I17 的断言随改名联动翻转，见“改哪些文件”）。
- **怎么验证**：`./gradlew test --tests '*ledger*' --tests '*account*' --tests '*bookkeeping*' --tests '*family*' --tests '*currency*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（端点清单 52；`AuditActionsMigrationTest` 认十一个取值；`ArchitectureRules` 的模块规则与无构造环——`CurrencyUsageQuery` 的接口在 `ledger/application`、实现在 `bookkeeping`，环经接口断开）。
- **步骤**：
  - [ ] 写 SET-U、SET-D、SET-I、SET-C 和 CUR-D01 的测试，跑，确认失败
  - [ ] 写 V0020；改 `Ledger` 的 `rename`、仓储加 `findForUpdate`、权限注释（聚合的 `changeSettings` 与异常类已在 Task 3）；改审计的动作、`AuditLog.detail` 的映射与 `recordLedgerSettingsChanged`；更新写死清单的测试（列 CSV、动作枚举）
  - [ ] 写 `CurrencyUsageQueryImpl`、`LedgerSettingsService`、控制器、`requireManageLedgerSettings`；`LedgerService` 加改名、`FamilyService.update` 接改名；`LedgerResponse` 的输出排序钉死
  - [ ] 重新导出 `openapi.json`，更新端点清单（52）
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加账本设置的接口、聚合规则、审计与改名联动`

### Task 7：币种清单与汇率查询的接口、余额与合计的折算、账户金额按币种输出

- **改哪些文件**：
  - 新建 `currency/api/CurrencyController.java`（`GET /api/v1/currencies`，只要登录，任何登录用户可读——全局字典）
  - 新建 `ledger/api/LedgerExchangeRateController.java`（`GET /api/v1/ledgers/{ledgerId}/exchange-rates`：先用 `LedgerAccessService` 判账本可读，再核 `source`/`target` 在账本启用的清单里——不在是 `SET_CURRENCY_NOT_FOUND`，然后调 `currency/application` 的 `ExchangeRateQueryService`；放在 `ledger/api` 是因为要先判账本——设计 2.3 节、1.8 节）
  - 修改 `bookkeeping/application/AccountService.java`（`list`、`get` 的响应：`balance` 按账户币种的小数位输出；`baseBalance`、`baseBalanceAsOf` 经 `ExchangeRateQueryService.rateToBase(账户币种, 本位币, 今天)`——同币种分支不查表、`asOfDate` 是今天；折不出的账户 `baseBalance` 为空、名称进 `unconvertedAccountNames`（按账户列表次序）；`totals` 改本位币口径、各账户先折算再相加；折算的取数与拼装的分工照 `AccountBalanceDomainService` 的现状结构，执行时核）、`bookkeeping/application/dto/AccountResponse.java`（加 `baseBalance`、`baseBalanceAsOf` 可空；金额按币种位输出）、`AccountTotals.java`（加 `unconvertedAccountNames`）
  - 修改 `services/api/openapi.json`（重新导出）、`shared/api/OpenApiContractTest.java`（加两条端点，54；`@DisplayName` 里逐 feature 的计数跟着改）
  - 测试：新建 `currency/CurrencyEndpointsIntegrationTest.java`（CUR-I 系列）；余额折算的集成用例新建 `bookkeeping/AccountBalanceConversionIntegrationTest.java` 或放 Task 3 之后的账户集成文件（以现状结构定）
- **用到的接口**：`CurrencyQueryService.listAll`（Task 1）、`ExchangeRateQueryService.rateToBase`（Task 2）、`LedgerAccessService.requireRead`、`AccountService` 现有编排。
- **要写的测试**：CUR-I01 到 CUR-I10（401、先改密码、31 项字典序、`ON_DATE`/`LATEST`/`NONE`、同币种、交叉、四种非法参数、成员可读别人 403、启停后当场补拉与重新启用补上、汇率数据全体账本共用——第二个账本启用同一币种不产生第二行）、BAL-U01、BAL-U02（合计折算与未折算名单的单元）、BAL-I01、BAL-I02、BAL-I04（折算余额与折算日期、合计本位币口径与未折算注明、没有启用外币的账本响应只多空值或默认值的字段）；BAL-I05 的 201 分支（放行的两个分支按账户币种的小数位输出：美元 `openingBalance` "1000.50"、日元 "-1000"——422 的三个分支已在 Task 3 拦下，这条用例在此变绿）；既有账户用例的金额断言按新输出修正。
- **怎么验证**：`./gradlew test --tests '*currency*' --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（端点清单 54）；`git diff services/api/openapi.json` 核对。
- **步骤**：
  - [ ] 写 CUR-I、BAL-U、BAL-I 的测试，跑，确认失败
  - [ ] 写两个控制器；改 `AccountService` 的折算编排和三个 DTO
  - [ ] 重新导出 `openapi.json`，更新端点清单（54）
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加币种清单和汇率查询接口并按本位币折算余额合计`

### Task 8：接口服务的收尾：契约清单、全量检查

- **改哪些文件**：`shared/api/OpenApiContractTest.java`（端点清单 54 条、`@DisplayName` 里的数量最后核一遍）、`services/api/openapi.json`（最后再导一次，`git diff` 核对只有 F-005 的东西）。无新的主代码改动。
- **要写的测试**：无新编号；F-001 到 F-005 的全部用例回归通过（有不通过的回到对应任务修）。
- **怎么验证**：`./gradlew cleanTest spotlessCheck check jacocoTestReport`（先导出 Docker 的两个环境变量；同一时间只跑一个 Gradle 进程；看结果文件的时间戳确认真的执行了），全部通过，领域层有分支的类每个不低于 90%（含 `currency.domain`、`ledger.domain`、`bookkeeping.domain` 的新类）；搜一遍本次新测试里的 `Instant.now()`、`LocalDate.now()`、`System.currentTimeMillis()`。
- **步骤**：
  - [ ] 核契约清单（端点数、可空字段、路径）
  - [ ] 跑全量检查；搜索违时的取时调用
  - [ ] 提交：`test(api): 核对多币种的契约清单并跑接口服务的全量检查`

## 5. 前端

前端任务的验证命令：在 `apps/web` 里 `pnpm gen:api` 之后依次跑 `pnpm format`、`pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`，退出码都是 0。接口服务跑着的时候（本机的整套环境，起法照 F-002 的 Task 15），每个任务收尾前在真实运行的应用里把新页面或改过的页面打开一遍，有数据、没数据、只启用人民币的账本各一次。

### Task 9：前端的底子：生成的类型、金额的规则工厂、显示与输入按币种、账户表单

- **改哪些文件**：
  - 跑 `pnpm gen:api`（Task 4、6、7 之后的 `openapi.json`；`types.gen.ts` 里出现 `settledAmount`、`exchangeRateSource`、`toAmount`、`conversionRate`、`baseBalance`、`baseBalanceAsOf`、`unconvertedAccountNames` 等新字段）
  - 新建 `features/currency/api.ts`（`fetchCurrencies()`，TanStack Query 缓存 `staleTime: 24h`；`decimalsOf(code)` 同步助手从缓存读、读不到静默回落 2）
  - 修改 `lib/amount-rules.ts`（加 `amountRulesForDecimals(decimals, currencyName?)` 工厂：空、数字、整数最多 15 位、小数最多 `decimals` 位、大于 0，顺序不变；文案“{币种名}最多 N 位小数”，不传名是“金额最多 N 位小数”；`AMOUNT_PATTERN` 保留为两位的默认）、`lib/format-amount.ts`（`formatAmount` 加 `decimals` 选项缺省 2；加 `formatWithCurrency(amount, currencyCode, options)`——外币带代码、本位币不带后缀）、各自测试（0、3、4 位的参数行；`amount-rules.test.ts` 里 `plainAmount` 的既有用例保留——助手仍被 `TransactionForm`、`AccountForm` 用来规范预填，工厂不替代它、不删；注释里“金额四位”的说法随按币种输出改写时把用例的描述一并对齐，行为断言不变）
  - 修改 `features/transactions/components/TransactionFields.tsx`（`amountRules()` 改调工厂并传 2——导出名和调用方式不变，三个表单的调用点不用改；`TRANSACTION_FIELDS` 白名单补 `exchangeRate`、`settledAmount`、`toAmount`）
  - 修改 `features/accounts/components/AccountForm.tsx`（期初余额、信用额度的规则按所选账户币种传小数位；“最多两位”的文案换成按币种的“最多 N 位小数”；期初可负、不带“大于 0”那条照旧）及 `AccountForm.test.tsx`
- **用到的接口**：`types.gen.ts` 的新字段、TanStack Query 的缓存用法（照 `features/categories` 的先例）。
- **产出的接口**：

```ts
// lib/amount-rules.ts
export function amountRulesForDecimals(decimals: number, currencyName?: string): Rule[];
// lib/format-amount.ts
export function formatAmount(amount: string,
  options?: { sign?: "auto" | "never"; decimals?: number }): string;
export function formatWithCurrency(amount: string, currencyCode: string,
  options?: { sign?: "auto" | "never" }): string;
// features/currency/api.ts
export function fetchCurrencies(): Promise<CurrenciesResponse>;
export function decimalsOf(code: string): number;
```

- **要写的测试**：WEB-U58（工厂表驱动：0、2、4 位，文案两种）、WEB-U59（显示表驱动：外币带代码、本位币不带、日元 0 位、缺省行为不变）、WEB-U64（账户表单按币种拦小数位、期初可负、额度两位）。
- **怎么验证**：上面那串命令；真实运行的应用里把账户表单在启用日元的账本和只启用人民币的账本各打开一遍。
- **步骤**：
  - [ ] 跑 `pnpm gen:api`，确认 `types.gen.ts` 里多了新字段
  - [ ] 写测试，跑，确认失败
  - [ ] 改 `amount-rules.ts`、`format-amount.ts`、`TransactionFields`、`AccountForm`、新建 `features/currency/api.ts`
  - [ ] 跑同一个命令，确认通过；真实应用里两种账本各看一遍账户表单
  - [ ] 提交：`feat(web): 让金额的输入和显示按币种并改账户表单的小数位`

### Task 10：记一笔和编辑：币种、汇率、实际扣款金额、手续费

- **改哪些文件**：
  - 修改 `app/(app)/transactions/new/page.tsx`、`app/(app)/transactions/[transactionId]/page.tsx`（把账本启用的币种清单和本位币交给表单）、`features/transactions/components/RecordTransactionForm.tsx`（“币种”下拉默认所选账户的币种、选项是启用清单、账本只启用一个币种时不显示；币种不同时：汇率按交易日期带出（`GET /ledgers/{ledgerId}/exchange-rates`，键含日期和币种对、缓存 `staleTime: 10 分钟`、失败降级为可手填）、折算金额与实扣默认实时算（decimal.js）、实扣大于折算出现手续费勾选框（差额按账户币种显示）、账户币种不是本位币且交易币种与账户相同时不显示汇率、显示折算金额取不到不能保存；422 明细照 `TRANSACTION_FIELDS` 落位、对不上的落表单上方）、`features/transactions/components/TransactionForm.tsx`（编辑：手动来源显示“恢复自动汇率”、点击后提交正文带 `restoreAutoRate: true`；改日期时自动来源按新日期重取、手动的保持）及各自测试、`features/transactions/test-fixtures.ts`（补外币交易与汇兑损益行的夹具）
- **用到的接口**：`GET /ledgers/{ledgerId}/exchange-rates`（Task 7）、`fetchCurrencies` 与 `decimalsOf`（Task 9）、`RecordTransactionRequest` 的新字段（Task 4）、`useFormSubmit`（照旧）。
- **要写的测试**：WEB-U53（两种启用清单下币种下拉的出现与否、账户表单选项只有启用的）、WEB-U54（带出汇率、折算与实扣联动）、WEB-U55（手续费勾选框的差额与出现条件）、WEB-U56（`NONE` 与请求失败的提示、手填、明细落位）、WEB-U57（账户币种不是本位币的情形）、WEB-U62（恢复自动汇率、改日期的重取与保持）。
- **怎么验证**：上面那串命令；真实运行的应用里启用美元后记一笔外币消费、只启用人民币的账本记一笔（和现在一样）各走一遍。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 改两个页面和两个表单、汇率取数的封装与缓存、夹具
  - [ ] 跑同一个命令，确认通过；真实应用里两种账本各记一笔
  - [ ] 提交：`feat(web): 让记一笔和编辑支持外币的币种、汇率与实际扣款金额`

### Task 11：转账表单的跨币种

- **改哪些文件**：修改 `app/(app)/transfers/new/page.tsx`、`features/transactions/components/TransferForm.tsx`（两个账户币种不同时显示汇率（默认自动，转出→转入）和转入金额（默认转出 × 汇率，按转入币种舍）；改哪个另一个跟着反算、以最后改的为准（decimal.js）；表单下方预览两条腿折算本位币的金额和预计的汇兑损益（正负和金额）；自动汇率取不到且两者都空时不能保存；同币种的表单和现在一样）及测试。
- **用到的接口**：`GET /ledgers/{ledgerId}/exchange-rates`（Task 10 已落的取数封装）、`RecordTransactionRequest.toAmount`（Task 5）。
- **要写的测试**：WEB-U63（汇率与转入金额互算、预览、取不到不能保存、同币种不变）。
- **怎么验证**：上面那串命令；真实运行的应用里跨币种转账一遍。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 改转账表单
  - [ ] 跑同一个命令，确认通过；真实应用里转一笔
  - [ ] 提交：`feat(web): 让转账表单支持跨币种的汇率与转入金额`

### Task 12：流水列表、详情、首页的折算显示与合计

- **改哪些文件**：
  - 修改 `features/transactions/components/TransactionList.tsx`（外币行金额后面两行显示原币金额（带币种）和折算的本位币金额；跨币种转账行显示转入金额（带币种）；汇兑损益行显示类型标签“汇兑收益/汇兑损失”、挂在转入账户名下、金额不加收支的正负号前缀）、`TransactionDetail.tsx`（原币金额、汇率（旁边标“自动/手动”）、实扣金额（有才显示）、本位币金额逐行展示；损益行显示关联的转账（链接到它的详情）、没有编辑入口）、`TransactionAmount.tsx`、`TransactionTotals.tsx`（按币种传 `decimals`、合计旁标本位币）
  - 修改 `features/ledger/components/LedgerOverview.tsx`（`CURRENCY_NAMES` 随币种清单扩、不写死）、`features/accounts/components/AccountListItem.tsx`（外币账户余额旁显示 `baseBalance`、折算日期只在账户币种不是本位币时显示）、`AccountTotals.tsx`（合计下方注“N 个账户的余额未折算（没有汇率数据），不计入合计”并列出账户名）及各自测试（`TransactionDetail.test.tsx` 的替身值从带列的 "12.5000" 改成按币种输出的 "12.50"——README 第 3 章点名的那条）、`features/transactions/test-fixtures.ts` 与账户夹具补损益行、外币行
- **用到的接口**：`TransactionResponse` 与 `AccountResponse` 的新字段（Task 9 的 `types.gen.ts`）、`formatWithCurrency`、`decimalsOf`（Task 9）。
- **要写的测试**：WEB-U60（列表的三种行）、WEB-U61（详情逐行与损益行的关联转账、无编辑入口）、WEB-U65（首页折算余额、未折算注明）、WEB-U67（只启用人民币的账本所有页面没有新内容——`LedgerOverview.test.tsx` 等既有用例照旧过）。
- **怎么验证**：上面那串命令；真实运行的应用里流水列表、详情、首页按启用外币与只启用人民币两种账本各看一遍。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 改列表、详情、首页的组件和夹具
  - [ ] 跑同一个命令，确认通过；真实应用里两种账本各看一遍
  - [ ] 提交：`feat(web): 让流水、详情和首页显示折算金额与本位币的合计`

### Task 13：账本设置页和导航

- **改哪些文件**：
  - 新建 `app/(app)/settings/ledger/page.tsx`（服务端组件：取 `GET /ledgers/{ledgerId}` 和 `GET /currencies`）、`features/ledger/settings/` 下的表单组件（客户端组件标 `"use client"`：类型和名称只读文本、家庭账本名称旁注“随家庭名称”；本位币只读显示、没有更换本位币的控件（需求第 46 条）；启用币种多选、选项是清单接口的全量、已启用的预选；`myRole` 是成员时表单只读、按钮不显示；保存失败的 422 明细落表单上方（`SET_CURRENCY_IN_USE` 带在用账户名）；成功后 `router.refresh()`）及测试
  - 修改 `features/ledger/api.ts`（加 `updateLedgerSettings`，照 `selectCurrentLedger` 的写法）、`features/app-shell/components/AppShell.tsx`（`NAV_ITEMS` 加“账本设置”指向 `/settings/ledger`，排在“分类与标签”之后）、`AppShell.test.tsx`（导航项数加一）
- **用到的接口**：`PUT /ledgers/{ledgerId}/settings`（Task 6）、`GET /currencies`（Task 7）、`FamilyResponse.myRole`、`currentLedger()`（`features/ledger/server-api.ts`）。
- **要写的测试**：WEB-U47（导航七项）、WEB-U48（个人账本的设置页：类型和名称只读文本、本位币只显示、没有更换的控件）、WEB-U49（家庭账本管理员有保存）、WEB-U50（下拉与多选、整体替换的正文、成功刷新、没有改本位币的控件）、WEB-U51（在用账户名的明细落位）、WEB-U52（成员只读无保存）、WEB-U66（页头不加本位币）。
- **怎么验证**：上面那串命令；真实运行的应用里个人账本、家庭账本（管理员与成员两个账号）、只启用人民币的账本各打开一遍设置页。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 写设置页与表单组件、`updateLedgerSettings`、导航项
  - [ ] 跑同一个命令，确认通过；真实应用里三种情形各看一遍
  - [ ] 提交：`feat(web): 加账本设置页和导航里的入口`

## 6. 端到端、文档与收尾

### Task 14：端到端三条；持续集成的替身与注册限流

- **改哪些文件**：新建 `apps/web/e2e/multi-currency.spec.ts`（串行分组照 `family.spec.ts` 的写法；`beforeAll` 经接口注册甲、乙并建家庭（甲管理员、乙成员），三条用例各自登录；E2E-21 标 `@smoke`；文件头写本文件的注册预算）；修改 `.github/workflows/ci.yml`（`.env.ci` 加 `APP_EXCHANGE_PROVIDER=fixed`；`APP_SECURITY_RATE_LIMIT_REGISTER_PER_MINUTE` 从 30 调到 40；注册预算的注释按 12/21/15/37 改写；登录限流的注释（60 的阈值）复核）、`apps/web/playwright.config.ts`（限流的旧说法改 40）、`e2e/auth.spec.ts`、`accounts.spec.ts`、`categories-and-search.spec.ts`、`family.spec.ts` 的文件头预算注释（总账加新分组的一行）。
- **用到的接口**：`e2e/support.ts` 的 `registerThroughApi`、登录的辅助（照 `family.spec.ts`）；三条用例的步骤照用例表：E2E-21 启用美元、记外币消费带手续费、按分类筛选、看首页（`fixed` 汇率 7.2、折算 720.00、手续费 0.50、现金余额 279.00）；E2E-22 跨币种转账（汇率 0.138889、转入 13.89、预览两腿 100.00/100.01、汇兑收益 0.01 挂美元现金、首页美元账户旁折算 100.01）；E2E-23 管理员改设置、成员看到只读（成员调接口 403 由 SET-I08 在集成层钉，端到端不发裸接口请求）。
- **产出的接口**：无。
- **要写的测试**：E2E-21、E2E-22、E2E-23。
- **怎么验证**：`pnpm test:e2e multi-currency` 在本机的整套环境里（接口服务的 jar、5433 的库、3000 的 `next start`，起法照 F-002 的 Task 15；跑之前停掉自己起在 3000 上的前端服务，配置里 `reuseExistingServer` 会复用它）三条通过；`pnpm test:e2e` 全部通过（F-001 到 F-004 的用例不变）；用一次故意失败的运行数注册的次数（让一条用例必然失败、开着重试，只跑这个文件，看库里多出来的用户数或接口服务的日志）：数出来和 12/21/15/37 的算法对不上，就在这一步把限流调够，并在执行记录里写明；在浏览器里核一遍 E2E-21 的几步。
- **步骤**：
  - [ ] 写三条用例，跑，确认失败
  - [ ] 对着实现修到通过（实现有问题回到对应的任务修，不在这条用例里绕）
  - [ ] 故意失败的运行数注册次数，核对预算的推算
  - [ ] 改 `ci.yml`、`playwright.config.ts` 和四个 spec 文件头的注释与阈值；跑全部端到端
  - [ ] 提交：`test(web): 加多币种的三条端到端用例并调注册的限流`

### Task 15：文档同步

照技术设计第 6 章的两张清单改（清单已随设计评审通过）；版本号按各文档 2026-12-29 的修订记录核对过，动笔之前再核一遍，这里写的都是升一级的估计。

- **改哪些文件**（第一张：已确认的文档）：
  - `docs/product/问题与澄清记录.md`：新增一条，编号按当时的最大号顺延（三个产品规则的结论、实现默认处理表、第 6 章清单的确认；v0.13 → v0.14）
  - `docs/technical/接口契约.md`：2.2 节金额行改为“四个字段是基础，外币消费加 `settledAmount`、`exchangeRateSource`，跨币种转账加 `toCurrency`、`toAmount`、`toBaseAmount`、`conversionRate`”与响应按币种位输出、2.3 节补 `/api/v1/currencies` 一行、第 3 章补 F-005 的三个接口、第 5 章登记 F-005（v0.8 → v0.9）
  - `docs/technical/数据模型.md`：3.6 节第 2 条改“按本位币的小数位”、补第 6 条汇率方向与 6 位小数的保证、第 4 章说明补两句、第 5 章登记 F-005（v0.7 → v0.8）
  - `docs/technical/总体架构.md`：3.3 节 `currency` 行改写为已实现的职责、3.4/3.5/3.7 节与第 7 章核对、第 5 章定时任务表加一行“更新汇率｜每天 08:30（上海时间）｜来自 F-005”（v0.6 → v0.7）
  - `docs/technical/安全设计.md`：第 9 章补“汇率数据源免密钥”、第 10 章补 `LEDGER_SETTINGS_CHANGED`（v0.7 → v0.8）
  - `docs/technical/部署架构.md`：4.1 节补 `APP_EXCHANGE_PROVIDER`、11 章补注持续集成的整套环境用替身（v0.6 → v0.7）
  - `docs/technical/技术选型记录.md`：T-11 追加核实注记（v0.5 → v0.6）
  - `standards/接口设计.md`：2.2 节金额字段表补 `settledAmount`、`exchangeRateSource`（v0.4 → v0.5）；`standards/数据库规范.md`：第 4 章的两处（v0.3 → v0.4）；`standards/代码规范.md`：2.2 节与 4.5 节（v0.7 → v0.8）
  - `docs/product/specs/04-多币种.md`（更正提案四处：FS-CUR-01 处理逻辑第 4 条更换本位币注 M1 不做、挪到后续里程碑；FS-CUR-06 处理逻辑第 2 条改“提示并拦下”；FS-CUR-06 处理逻辑第 3 条改“按本位币的小数位”；2.2 汇率的来源枚举注“手动不进汇率表”；v0.1 → v0.2）、`docs/product/用户故事与操作流程.md`（US-CUR-01 的“更换本位币后，报表按新本位币重新折算”注 M1 不做、挪到后续里程碑；v0.4 → v0.5）、`docs/product/specs/13-通用与设置.md`（更正提案：输入字段表的名称、图标两行删除，处理逻辑的目标句改“修改账本启用的币种”，领域对象字段表的两行保留；v0.2 → v0.3）、`docs/product/specs/00-总览.md`（GR-13、BR-12；v0.3 → v0.4）
  - `docs/technical/README.md`（文档一览里五份升版本的技术文档和技术选型记录的版本号——设计第 6 章第一张表）、`CLAUDE.md`（定时任务与账本设置写路径排它锁的两句、进度句）、`services/api/README.md`（`currency` 模块说明、`Money` 的说法、环境变量表）、`apps/web/README.md`（金额的规则与显示、目录树、e2e 清单）、`deploy/README.md`（2.4 节补 `APP_EXCHANGE_PROVIDER=fixed`）——只改内容、不升版本
- **第二张：前面 feature 留下的**：F-002 遗留第 4 条标注两半已处理；F-002 需求里汇率来源的说法标注已落地；F-003 决策的合计口径在 F-005 的执行记录里回应；F-004 执行记录“切换器显示旧名”的结论标注随 `renameFamilyLedger` 作废；F-004 测试与验收遗留第 11 条两边标注；F-001 执行记录 `JpaEnabledCurrencies` 的核对（Task 6 实现时核：仍无人用就随本次删除，删的话落在这个任务之前）；F-001 执行记录“聚合还没有修改的方法……出现修改账本的方法时补一个往返用例”的标注（往返用例 SET-D03 已随 Task 6 落，F-001 与 F-005 两边的清单都标注）。
- **怎么验证**：`python3 scripts/check-docs.py` 四项核对通过（先 `export LANG=en_US.UTF-8`）。
- **步骤**：
  - [ ] 改问题与澄清记录和三份产品规格
  - [ ] 改五份技术文档、三份规范
  - [ ] 改两个代码库的 README、`CLAUDE.md`、`deploy/README.md` 和前四个 feature 的标注
  - [ ] 跑 `check-docs.py`
  - [ ] 提交：`docs: 同步 F-005 涉及的文档`

### Task 16：收尾：整条分支的评审、执行记录、测试与验收、PR

- **做什么**：整条分支的评审按范围拆开（接口服务的领域与并发、接口服务的接口与安全、前端、文档），每一路的发现先对着代码核实再改；执行记录写全（每个任务的结果、执行中的调整、端到端注册预算按故意失败的运行核对后的实证数）；[测试与验收](../testing/README.md)写覆盖率、端到端的结果、遗留问题表，手工验收 MAN-34 到 MAN-39 的要点写进去（合并后由产品负责人在测试环境核对——测试服务器的汇率数据源是真实的 Frankfurter，自动化全部用替身）；`features/README.md` 的状态改成“测试中”、`features/F-005-multi-currency/README.md` 的名片和关联的 PR；开 PR（正文照前四个 feature 的写法：做了什么、怎么验的、遗留什么），等四项检查（文档、前端、接口服务、端到端）通过。
- **怎么验证**：两个代码库的全部检查通过；`gh pr checks` 四项通过；合并之后盯 main 上的全量运行。
- **步骤**：
  - [ ] 四路评审，逐条核实、修改
  - [ ] 写执行记录、测试与验收、更新两个 README
  - [ ] 推送、开 PR、等四项检查
  - [ ] 控制者用 squash 合并；盯 main 上的全量运行

## 7. 用例到任务的对照

自动化的用例一共 137 条（六份用例的 143 条里去掉 6 条手工验收）。每条落在能让它跑起来的那个任务里；数出来的对照见同目录的 `check-plan-coverage.py`。

| 任务 | 落在这里的用例 |
|---|---|
| 1 | CUR-U01、CUR-U03；CUR-D02 到 CUR-D05 |
| 2 | CUR-U02、CUR-U04 到 CUR-U12 |
| 3 | FX-U01 到 FX-U04；FX-D01 到 FX-D05；TRF-D01、TRF-D02；SET-U01 到 SET-U03；BAL-I05 的 422 分支 |
| 4 | FX-U05、FX-U06；FX-I01 到 FX-I13、FX-I15、FX-I16；FX-D06；FX-I17 到 FX-I20（Task 4 落地后的补充修复，见[执行记录](../execution/README.md)Task 4 一节）；FX-I21、FX-I22（收尾的整条分支评审补的，见整体评审一节） |
| 5 | TRF-U01 到 TRF-U03；FX-I14；TRF-I01 到 TRF-I12；TRF-I13（收尾的整条分支评审补的，见整体评审一节）；TRF-D03、TRF-D04；BAL-D01、BAL-D02、BAL-I03 |
| 6 | CUR-D01；SET-U04 到 SET-U06；SET-D01 到 SET-D03；SET-I01 到 SET-I13；SET-C01 |
| 7 | CUR-I01 到 CUR-I10；BAL-U01、BAL-U02；BAL-I01、BAL-I02、BAL-I04；BAL-I05 的 201 分支 |
| 8 | 无新用例；全量回归 |
| 9 | WEB-U58、WEB-U59、WEB-U64 |
| 10 | WEB-U53 到 WEB-U57、WEB-U62 |
| 11 | WEB-U63 |
| 12 | WEB-U60、WEB-U61、WEB-U65、WEB-U67 |
| 13 | WEB-U47 到 WEB-U52、WEB-U66 |
| 14 | E2E-21 到 E2E-23 |
| 15、16 | 不落自动化的用例；手工验收 MAN-34 到 MAN-39 的要点由 Task 16 写进测试与验收 |

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.1 | 2026-12-29 | 首次写成，评审通过（16 个任务）；过程和问题清单见[计划评审](评审.md) |
| v0.2 | 2026-12-30 | 执行中的一处更正（见[执行记录](../execution/README.md)）：用例 v0.3 新增的 FX-I17 到 FX-I20（编辑时汇率所属的币种对变了就重新解析，产品负责人 2026-12-29 确认）落在 Task 4 落地后的补充修复里，第 7 节的对照表补上这四条，第 1 节和第 7 节的用例数改成数出来的（自动化 134、总 140） |
| v0.3 | 2026-12-30 | 用例 v0.8 新增的 FX-I21、FX-I22（账本停用币种后编辑那个币种的已有交易）落在收尾的修复里，第 7 节的对照表补上，用例数改成 136/142 |
| v0.4 | 2026-12-30 | 用例 v0.9 新增的 TRF-I13（编辑转账换转出账户时行的币种跟着新账户）落在收尾的修复里，第 7 节的对照表补上，用例数改成 137/143 |
