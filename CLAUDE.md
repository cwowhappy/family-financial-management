# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概览

家庭财务管理系统：以“家庭账本”为核心的多用户产品，把收支、资产、负债和保险放进一本账里统一管理，支持多币种。这是一个 monorepo，每个目录的入口是它的 `README.md`：

- `apps/web`：Web 前端。Next.js（App Router）、React、TypeScript，跑在 Node.js 26 上，pnpm 管理依赖。
- `services/api`：接口服务。Java 21、Spring Boot，用 Gradle 的 wrapper 构建，数据库是 PostgreSQL 18。
- `docs/`、`standards/`、`features/`：文档、规范、feature 的过程文档，见下一节。
- `deploy/`：开发环境和测试环境的 Docker Compose 编排、Caddy 的配置、备份和部署的脚本。

框架和工具的版本以两个代码库自己的构建文件为准（`package.json`、`build.gradle.kts`）。

**当前进度**：M0（工程准备）已完成。M1 基础记账进行中（2026-12-26 开工，计划完成日 2027-01-02），拆成 6 个 feature，依次是注册登录与个人账本、资金账户与记账、分类标签与流水查找、家庭与成员、多币种与账本设置、账号安全与收尾；第一个 F-001 已合并进 `main`，状态是测试中（等手工验收）；第二个 F-002 资金账户与记账已合并进 `main`，状态是测试中（等手工验收）；第三个 F-003 分类标签与流水查找已合并进 `main`，状态是测试中（等手工验收）；第四个 F-004 家庭与成员已合并进 `main`，状态是测试中（等手工验收）；第五个 F-005 多币种与账本设置已合并进 `main`，状态是测试中（等手工验收）；第六个 F-006 账号安全与收尾已合并进 `main`，状态是测试中（等手工验收）；M1 的六个 feature 到此全部合并，里程碑的关闭等产品负责人验收。业务模块、登录和业务表随各 feature 增加，做哪个 feature 先读它自己的目录。最新的进度看 [README](README.md) 的“当前进度”、[里程碑](docs/product/里程碑.md)和 [feature 开发](features/README.md)的索引。

**语言**：文档、注释、提交信息、测试的名称（Java 的 `@DisplayName`、前端的 `it('…')`）都用中文；标识符、目录名、Git 的分支名用英文。

## 三类文档，权威不同

| 目录 | 是什么 | 里面有什么 |
|---|---|---|
| `docs/` | 描述 | `product/` 回答做什么：功能清单、用户故事、功能规格（总览加 13 个模块）、里程碑、澄清记录。`technical/` 回答怎么实现：总体架构、技术选型记录、数据模型、接口契约、安全设计、部署架构 |
| `standards/` | 必须遵守的规则 | 8 份：协作流程、分支与提交、代码规范、接口设计、数据库规范、测试规范、安全与隐私规范、评审与发布 |
| `features/` | 每个 feature 的过程文档 | 目录是 `F-序号-英文短名/`，新建时整目录复制 `_template/`。里面是七个目录，入口都是 `README.md`：`requirements/` 需求规格、`design/` 技术设计、`adr/` 技术决策记录、`test-cases/` 测试用例、`plan/` 计划、`execution/` 执行记录、`testing/` 测试与验收。需求规格、技术设计、测试用例、计划四个目录里另有一份 `评审.md`。这里只放文档，代码在两个代码库里 |

改之前先分清改的是哪一类：

- **功能规格是需求的依据。** 编号的约定：功能点 `FS-模块码-序号`，用户故事 `US-模块码-序号`，业务规则 `BR-序号`，通用规则 `GR-序号`。
- **规格有问题就先澄清。** 有疑问、缺漏或不清楚的地方，向产品负责人一次问一个，结果记入[问题与澄清记录](docs/product/问题与澄清记录.md)，再改文档。需求规格只引用规格，不在 feature 里改需求。
- **改文档的约定**在[文档](docs/README.md)的“维护约定”里。最常用的三条：内容有变化就升一个小版本并记上日期；改“已确认”的文档之前，先向产品负责人说明并得到确认，改动记入澄清记录；按[产品文档](docs/product/README.md)的对照表同步上下游，不只改一处。
- **feature 按“提出、需求、设计、开发、测试、验收、发布”推进，每一道门是一次评审**，结论和问题清单记在对应目录的 `评审.md` 里。需求评审由产品负责人通过才进入设计；设计、测试用例、计划三份评审都通过才进入开发。开发时按计划实现，每个任务的执行情况记进 `execution/`。文档跟着代码一起改：接口和数据先写进技术设计（`design/README.md`），做过的取舍记进 `adr/`，全局设计有变化就更新技术文档。

## 命令

两个代码库各自在自己的目录里构建，仓库根目录没有统一的构建。

### 接口服务（在 `services/api` 下执行）

| 命令 | 作用 |
|---|---|
| `./gradlew bootRun` | 启动，监听 8080。默认激活 `local` 配置：日志是 DEBUG，接口文档公开在 `/swagger-ui.html` |
| `./gradlew check` | **提交之前要跑通**。依次是格式（Spotless）、静态检查（Checkstyle）、全部测试、架构规则、两条覆盖率底线（整体行 90%、分支 80%；领域层里计算类的分支覆盖率不低于 90%）。持续集成跑的就是它 |
| `./gradlew check jacocoTestReport` | 同上，加上覆盖率的报告，在 `build/reports/jacoco` |
| `./gradlew test` | 全部测试。需要 Docker：连接数据库的测试用 Testcontainers 起临时的 PostgreSQL |
| `./gradlew test --tests '*MoneyTest'` | 只跑一个测试类 |
| `./gradlew test --tests '*MoneyTest.rejectsDifferentCurrencies'` | 只跑一个测试方法。按 Java 的方法名匹配，不是 `@DisplayName` 里的中文 |
| `./gradlew spotlessApply` | 自动格式化，格式以它的结果为准 |
| `./gradlew exportOpenApi` | 重新导出接口的契约文件 `openapi.json`。接口变了先导出、再提交，否则 `check` 里的契约测试会失败 |

`bootRun` 需要一个数据库：在仓库根目录执行 `docker compose -f deploy/compose.dev.yaml up -d`，启动开发用的 PostgreSQL，监听 `127.0.0.1:5433`，库名、账号、密码默认都是 `familyfinance`。macOS 上用 colima 时，跑连接数据库的测试之前要先导出两个环境变量，见[部署](deploy/README.md)的 2.3 节。

写连接数据库的测试：类上标 `@IntegrationTest` 并继承 `AbstractIntegrationTest`（都在 `support/` 下）。它把整个服务真正启动起来，连上 Testcontainers 的 PostgreSQL 18，并额外加载 `db/migration/test` 下的迁移。整个测试进程共用这一个容器。

### Web 前端（在 `apps/web` 下执行）

| 命令 | 作用 |
|---|---|
| `pnpm install --frozen-lockfile` | 安装依赖。锁文件和 `package.json` 不一致时直接失败 |
| `pnpm dev` | 启动，监听 3000。同源的 `/api/v1` 由 Next.js 转给本机 8080 上的接口服务 |
| `pnpm format` | 用 Prettier 格式化。Markdown 不在它的范围内 |
| `pnpm lint` | ESLint |
| `pnpm typecheck` | 类型检查 |
| `pnpm gen:api` | 从接口服务导出的 `openapi.json` 重新生成类型到 `src/lib/api/types.gen.ts`。接口变了先重新导出、再跑这个，生成的文件要一起提交 |
| `pnpm test` | Vitest 单元测试。`pnpm test:watch` 在改了代码后自动重跑 |
| `pnpm exec vitest run src/lib/api-client.test.ts` | 只跑一个测试文件 |
| `pnpm exec vitest run src/lib/api-client.test.ts -t "请求超时：TIMEOUT"` | 只跑一个用例。`-t` 匹配 `it('…')` 里的名字 |
| `pnpm test:e2e` | Playwright 的端到端测试。它自己构建并启动前端，接口服务要先启动 |
| `pnpm build` | 生产构建 |

提交之前 `format`、`lint`、`typecheck`、`test` 四样都要跑通。第一次跑端到端测试之前先执行 `pnpm exec playwright install chromium`。单元测试里接口的调用一律用替身，不访问真实的接口服务。

### 文档和持续集成

- `python3 scripts/check-docs.py`（在仓库根目录）：文档的核对，改过 Markdown 就跑一遍，见下面“容易做错的地方”。
- 持续集成（[ci.yml](.github/workflows/ci.yml)）在每个 PR 和每次 push 到 `main` 上跑：文档核对；前端的格式、静态检查、类型检查、单元测试、构建；接口服务的 `check`；然后在 Docker Compose 起的整套环境上跑端到端测试。PR 里只跑标了 `@smoke` 的用例，`main` 上跑全部。持续集成失败时不能合并。
- 合并进 `main` 并且持续集成通过之后，[deploy-test.yml](.github/workflows/deploy-test.yml) 构建两个镜像并部署到测试环境，由仓库变量 `DEPLOY_TEST_ENABLED` 开关。

## 架构

### 系统组成

同源部署，浏览器只访问一个域名。[Caddy](deploy/caddy/Caddyfile) 把 `/api/*` 转给接口服务，其余的转给前端，并统一加上安全相关的响应头。`/actuator` 不转发，只在容器网络里能访问。本机开发时没有 Caddy，由 `next.config.ts` 的 rewrites 把 `/api/v1` 转给接口服务。

接口服务是一个**模块化单体**：一个服务、一个代码库、一个数据库，内部按业务域分成模块。

### 服务端：按 DDD 分层

包根是 `io.github.cwowhappy.familyfinance`。**业务模块是一个限界上下文**，每个模块四层，依赖只能顺着这个方向：`api` → `application` → `domain` ← `infrastructure`。

| 层 | 放什么 |
|---|---|
| `api` | Controller、只和 HTTP 有关的 DTO。只做四件事：接收参数、校验、调用应用服务、转换响应 |
| `application` | 应用服务：一个用例一个公开方法，是事务的边界，也是权限校验的入口。只负责编排，业务规则写在领域层 |
| `domain` | 聚合根、实体、值对象、领域服务、领域事件、领域异常，以及仓储和网关的**接口**。不依赖 Spring、Jackson 这些组件，JPA 的注解可以用 |
| `infrastructure` | 仓储的实现（Spring Data JPA）、访问外部服务的适配器 |

模块怎么分、每个模块负责哪些实体、聚合怎么划分，在[总体架构](docs/technical/总体架构.md)第 3 章。根包下第一层的子包，除了 `shared` 和 `config`，都算业务模块。

- `shared` 是**共享内核**，不是业务模块，也不依赖任何模块。现在有四部分：`shared/domain`（金额的值对象 `Money`、领域异常的基类、错误码、UUIDv7 标识的生成器 `UuidV7Generator`、业务日期的时区和“今天” `BusinessDates`、字段加密的端口 `FieldCipher`）、`shared/api`（健康检查、统一的错误处理、请求标识和请求日志、跨站请求伪造的过滤器 `SameOriginRequestFilter`、取当前用户的 `CurrentUser`、从请求里读客户端信息的 `ClientRequests`）、`shared/application`（`ClientRequests.of` 返回的 `ClientInfo`、字段加密的配置 `FieldEncryptionProperties`——F-006 起；没有需要编排的用例）和 `shared/infrastructure`（各模块共用的技术实现，F-006 起：字段加密的实现 `AesGcmFieldCipher`、日志里手机号掩码的转换规则 `MaskingMessageConverter`）。
- `config` 放 Spring 的配置类，负责装配。

**这些规则由 ArchUnit 强制执行。** 规则写在测试代码的 [ArchitectureRules](services/api/src/test/java/io/github/cwowhappy/familyfinance/architecture/ArchitectureRules.java) 里：`ArchitectureTest` 用它检查主代码，`ArchitectureRulesTest` 再用一组故意违规的类验证每条规则都确实拦得住。按模块生成的那两条（模块只公开它的应用层、共享内核不依赖模块）随着代码里出现的模块自动生效。

**模块之间**只通过对方 `application` 层公开的服务协作，传递的是 DTO，不是领域对象。有四个模块承担专门的职责：

- `bookkeeping`：交易只由它的应用服务产生。`debt`、`asset`、`insurance`、`income`、`dataimport` 要记交易时调用它，并带上交易的来源。
- `ledger`：账本的权限只由它判定，各模块的用例在入口处调用。
- `currency`：汇率的获取和折算只由它提供。
- `report`：用 SQL 只读地读各模块的表做统计。

外部服务走防腐层：`domain` 里定义 `XxxGateway` 接口，`infrastructure` 里是 `XxxAdapter`。

**写业务模块时照着 `sample`。** `src/test/…/sample` 是一个完整的样例模块，只在测试里用，演示了聚合根、仓储的接口、仓储的实现和迁移这条链路。里面两个容易漏的细节：主键是 UUIDv7——样例由 Hibernate 在保存时生成，业务聚合改成在构造时用 `shared/domain` 的 `UuidV7Generator` 生成、应用赋值，不靠 Hibernate；聚合里不存时钟：创建时间和修改时间由调用方传入（工厂和修改方法都带 `now`），`@PrePersist`、`@PostLoad` 只补“已保存”的标记，不取时间；应用里的 `Clock` 在 `config/DomainConfig` 里截断到微秒再注入（F-002 起的写法）。数据库的 `timestamptz` 只存到微秒，不截断的话，测试会在本机的 Mac 上通过、在持续集成上失败。

### 已经就位的横切部分

业务模块接上来就会经过它们，不用各写一套：

- **请求标识**：`RequestIdFilter` 给每个请求一个 `X-Request-Id`，写进这条请求的每一条日志，也写进错误响应。请求日志只记方法、路径、状态码和耗时。
- **默认拒绝**：`SecurityConfig` 里除了公开的路径（健康检查、注册、登录、退出登录、找回密码的两条、微信授权的回调，以及 `local` 配置下公开的接口文档），所有接口都要认证，没有登录返回 401。
- **统一的错误响应**：领域的规则不满足时抛出 `DomainException` 的子类（定义在模块的 `domain/exception` 下，带错误码），由 `GlobalExceptionHandler` 转换成 `{ code, message, details, requestId }`。业务规则的错误码一律是 422。参数校验失败是 `VALIDATION_FAILED`，`details` 里每一项的 `code` 由 Bean Validation 的约束名转来，例如 `NotBlank` 变成 `NOT_BLANK`。`message` 是给人看的中文，可以直接展示给用户。
- **JSON**：`JsonConfig` 把所有 `BigDecimal` 在响应里输出成十进制的字符串，例如 `"1234.56"`，DTO 里不用逐个字段加注解。请求里字符串和数字都接受。
- **表结构**：只由 Flyway 的迁移创建（`src/main/resources/db/migration`，文件名 `V<四位序号>__<英文描述>.sql`），Hibernate 只做核对（`ddl-auto: validate`）。只在测试里用的迁移放在 `db/migration/test`。已经合并进 `main` 的迁移只追加、不修改，并且要向前兼容，因为应用回滚之后还要能运行。
- **定时任务**：`@Scheduled` 的支持和调度线程池（2 个线程）在 `config/SchedulingConfig`；任务的方法随 feature 写在自己的业务模块里（F-001 的两个清理任务、F-002 清除已删除交易和过期幂等键的任务、F-005 每天更新汇率的任务），周期和时区登记在[总体架构](docs/technical/总体架构.md)第 5 章。
- **幂等和行锁**（F-002 起）：要求幂等键的接口（记一笔、转账）在应用服务的事务里先把键存进 `idempotency_keys` 表，重复的请求返回第一次的结果；改账户资金的写操作先按标识从小到大锁涉及的账户的行，账户和交易不加乐观锁的 `version` 列（F-002 的决策 04 至 06）；改分类的写操作和记账、编辑流水引用分类时也先锁分类的行（F-003 的决策 04）；账本设置的写路径（改启用的币种，以及家庭改名联动账本改名）先锁账本的行——排它锁（`LedgerRepository.findForUpdate`，F-005）。

### 账本是数据隔离的锚点

任何业务数据都归属于一个账本，个人账本只有本人可见，家庭的管理员也不行。账本下的资源一律挂在 `/api/v1/ledgers/{ledgerId}/…` 下，账本的标识只从路径里取，由统一的地方解析之后再交给用例。

隔离靠四道防线叠加，任何一道漏了，后面的还能拦住：

1. 认证的过滤器。
2. `ledger` 模块统一的权限判定。
3. 数据访问层：属于账本的表都带 `ledger_id`，仓储的每个查询方法都带账本的标识，引用账本内对象的列用复合外键。
4. 测试：每个接口至少四个用例，分别是未登录 401、没有权限 403、访问别人的账本 403 并且响应里没有任何数据、有权限时结果正确。

**登录已由 F-001 实现**（用户名和密码，注册凭邀请码）：会话存在服务端，浏览器用 HttpOnly 的 Cookie `ffm_session` 携带；跨站请求伪造的防护不用 Spring 的令牌，由 `shared/api` 的 `SameOriginRequestFilter` 在认证之前做同源校验；注册、登录和查看、接受邀请按客户端地址限流（环境变量 `APP_SECURITY_RATE_LIMIT_REGISTER_PER_MINUTE`、`APP_SECURITY_RATE_LIMIT_LOGIN_PER_MINUTE`、`APP_SECURITY_RATE_LIMIT_JOIN_PER_MINUTE`）；登录、退出、修改密码、重置密码和家庭的五个动作记审计日志。四道防线里第一道和第二道已就位，越权的用例跟接口一起写。手机号和微信的绑定、找回密码已由 F-006 实现：手机号在库里是 AES-256-GCM 的密文加盲索引，明文只对本人返回；找回密码按用户名开始（没绑定手机号的走运维命令重置），解绑要输当前密码，找回密码的两条公开接口和账号安全的五条登录态接口按地址或按用户限流——接口与错误码见[接口契约](docs/technical/接口契约.md)、[安全设计](docs/technical/安全设计.md)。

### 金额

金额全程是十进制，不经过浮点数：服务端用 `BigDecimal` 和值对象 `Money`，库里用 `numeric`，接口和前端里是十进制的字符串。ArchUnit 有一条规则拦着主代码里的 `new BigDecimal(double)` 和 `BigDecimal.valueOf(double)`。

### 前端

- `src/app/` 只负责路由，页面内容写在功能的组件里。
- `src/features/<功能>/` 一个功能一个目录，组件、hooks、接口调用都放在里面；多个功能共用的组件才提升到 `src/components/`。
- `src/lib/` 是基础设施。页面里一律通过 `api-client.ts` 的 `apiClient` 发请求：同源的 `/api/v1`、Cookie、超时、错误的转换都在那里，接口返回的错误转换成 `ApiError`，它的 `message` 可以直接展示。服务端组件取数用 `server-request.ts`，它走内部的 `API_INTERNAL_URL` 并带上用户的 Cookie。
- 金额的输入和显示、业务日期的“今天”用 `src/lib/` 里的公共实现，不要各写一份：金额是 `amount-rules.ts`（文本框加共用的校验规则）和 `format-amount.ts`（显示的格式化函数），“今天”是 `ledger-date.ts`（按账本的时区 Asia/Shanghai 算，不用浏览器本机的日期）。
- 地址栏的参数统一用 `src/lib/query-params.ts` 读（`firstParam`、`listParam`）；表单提交用 `src/lib/use-form-submit.ts` 的 `useFormSubmit`，列表上单项动作的失败状态用 `src/lib/use-item-action.ts` 的 `useItemAction`，不要各写一份。
- 默认是服务端组件。需要状态、事件或浏览器的接口时才写 `'use client'`，并尽量放在组件树的叶子节点上。被服务端的页面直接引用、用了 antd 的组件必须标 `'use client'`：`Typography.Text` 这类挂在对象上的组件在服务端组件里取出来是 `undefined`，有数据的页面会 500，单元测试和构建都照不到（例子和原因见 `features/transactions/components/TransactionTotals.tsx` 开头的注释）。
- `next.config.ts` 里特意关闭了 Cache Components：这是登录后使用的应用，页面以客户端渲染为主，数据按请求实时取，不预渲染也不缓存。

## 动手之前，按要做的事读对应的文档

规范是必须遵守的，评审时逐条对照。其中很多要求工具管不到，ArchUnit 也只覆盖了一部分。

| 要做的事 | 先读 |
|---|---|
| 写或改服务端的代码 | [代码规范](standards/代码规范.md)第 2、3 章 |
| 写或改前端的代码 | [代码规范](standards/代码规范.md)第 2、4 章 |
| 实现一个功能点 | [功能规格总览](docs/product/specs/00-总览.md)（第 2 章术语表、第 3 章领域模型、第 4 章通用规则）和对应模块的规格，入口是[功能规格的阅读入口](docs/product/specs/README.md) |
| 新增或修改接口 | [接口设计](standards/接口设计.md)、[接口契约](docs/technical/接口契约.md) |
| 新增表、列、迁移 | [数据库规范](standards/数据库规范.md)、[数据模型](docs/technical/数据模型.md) |
| 涉及登录、权限、账本隔离、加密、日志 | [安全与隐私规范](standards/安全与隐私规范.md)、[安全设计](docs/technical/安全设计.md) |
| 写测试 | [测试规范](standards/测试规范.md) |
| 设计模块、聚合，或模块之间怎么协作 | [总体架构](docs/technical/总体架构.md)第 3 章 |
| 要引入新的库或依赖 | [技术选型记录](docs/technical/技术选型记录.md)。影响全局的选型记在这里，第 4 章是留到以后再定的 |
| 开始一个 feature | [feature 开发](features/README.md)、[协作流程](standards/协作流程.md) |
| 切分支、写提交信息、提 PR | [分支与提交](standards/分支与提交.md)、[评审与发布](standards/评审与发布.md) |
| 改文档 | [文档](docs/README.md)的“维护约定” |
| 对产品的规则有疑问 | [问题与澄清记录](docs/product/问题与澄清记录.md) |
| 了解某个代码库或目录的细节 | 它的 `README.md`：[Web 前端](apps/web/README.md)、[接口服务](services/api/README.md)、[部署](deploy/README.md) |

## 用 Superpowers 开发 feature

Superpowers 的流程和[协作流程](standards/协作流程.md)说的是同一件事。它产出的文档一律落进 feature 自己的目录，写法见 [feature 开发](features/README.md)。

| Superpowers 的产出 | 在这个仓库里 |
|---|---|
| brainstorming 的澄清和设计稿 | `requirements/README.md` 写范围、验收标准和不包含的范围；`design/README.md` 写五件事；比较过的做法写进 `adr/`，一条决策一条记录 |
| writing-plans 的计划 | `plan/README.md` |
| 执行时每个任务的完成情况、和计划不一致时的裁决、延后的小问题 | `execution/README.md`，边执行边记。Superpowers 把这些记在 `.superpowers/sdd/` 的台账里，那个目录收尾时会删除 |
| 开工前对任务间接口的核对、每个任务的评审、整条分支的最终评审 | `execution/README.md` 的“开工前的核对”、每个任务的“评审结果”、“整体评审” |
| 收尾时延后处理的事项 | `testing/README.md` 的遗留问题，并写进 PR 的描述 |

它有几处默认做法在这里不适用：

- **设计稿和计划放 feature 目录**，见上表。它默认的 `docs/superpowers/` 在这里不建。
- **开发之前四份评审都要通过。** 在 Superpowers 里批准了设计稿只是其中一步；需求、设计、测试用例、计划各自的 `评审.md` 状态都是“已通过”才能开工。评审的结论和发现的问题写进对应的 `评审.md`。
- **计划要能让它的执行工具切开。** 任务标题写成 `Task N：说明`，`Task` 是英文；每个任务有带复选框的步骤；一份计划一个文件。
- **分支名用 feature 的目录名**，例如 `feature/f-001-basic-ledger`。它默认拿计划文件名当分支名，在这里会得到 `README`。
- **收尾选“推送并建 PR”。** 仓库只通过 PR 合进 `main`，不在本地合并。
- **计划里的提交步骤按仓库的格式写提交信息**：中文，`类型(范围): 一句话说明`。
- **状态跟着环节走。** 进入开发、测试、验收时，同步 feature 的 `README.md`、`features/README.md` 的索引和 GitHub 上的 issue。

隔离工作区用 `.worktrees/`，已经忽略。`.superpowers/` 自带忽略规则，里面的东西不提交。

不属于 feature 的工作（修复、杂项、文档改动）不建 feature 目录。小改动直接在分支上做，用 PR 说清楚；确实要先写设计和计划的，先问放在哪里。

## 容易做错的地方

**Git**（细则见[分支与提交](standards/分支与提交.md)）

- 工作在分支上做，通过 PR 以 squash merge 合进 `main`，不直接往 `main` 上提交或推送。
- 分支名是 `类型/英文短名`，类型是 `feature`、`fix`、`docs`、`chore`、`release` 之一，只用小写字母、数字、连字符和斜线。feature 的分支用 feature 的目录名转成小写，例如 `feature/f-001-basic-ledger`。
- 提交信息的格式是 `<类型>(<范围>): <一句话说明>`。一句话说明用中文，以动词开头，不超过 50 个字，结尾不加句号。类型有 `feat`、`fix`、`docs`、`style`、`refactor`、`test`、`perf`、`build`、`ci`、`chore`、`revert`；范围写 `web`、`api`、`docs`、`standards`、`features`、`deploy`、`ci`。正文写原因和影响，涉及产品规则的写出澄清记录的编号；脚注写关联的 issue 和 feature，例如 `Closes #12`、`Feature: F-001`。
- 一次提交只做一件事，格式化和逻辑修改分成两次提交。把 `main` 的更新拿进自己的分支用 merge；rebase 只用于自己独占、还没有人基于它开工的分支。
- PR 的描述写清楚五件事：做了什么，为什么，怎么验证的，关联的 issue 和 feature，对数据和接口的影响。独自开发时由作者对照[评审与发布](standards/评审与发布.md)的清单自审，并在 PR 的描述里写明结论。

**文档**

- `python3 scripts/check-docs.py` 检查仓库里**所有**的 Markdown 文件，本文件也在内：相对链接都要指向存在的文件；在产品文档之外引用的编号（FS、US、BR、GR、SEC-R、NTF-R、Q）都要在产品文档里有定义。另外，各个 `README.md` 和 `docs/technical`、`standards`、`features` 里不留没写完的痕迹，例如 TODO、TBD、待补充、占位。
- 这个仓库是公开的。公网的地址、SSH 的端口只放在 GitHub Secrets 里，文档里不登记。

**代码**

- 类名、表名、接口字段名用术语表里的英文，不另造同义词。最容易混的几个：登录的账号是 `User`，`Account` 专指资金账户；亲友之间的借款是 `PersonalLoan`，房贷、车贷是 `Loan`；`Liability` 只是领域里的概念，没有同名的实体。
- 实现了一条业务规则，就在实现它的方法和测试上用注释写出编号（FS、BR、GR）。规格里每个功能点的“异常与边界”逐条变成用例。
- 金额、账号、手机号、密码、验证码、令牌、密钥都不写进日志。前端的 `src/` 里不写 `console`，ESLint 会报错。
- 前端的组件库是 Ant Design 6，样式用它的主题加 CSS Modules，接口的类型由 `pnpm gen:api` 从服务端导出的 OpenAPI 文件生成，页面的内容安全策略由 `src/proxy.ts` 逐个请求生成（技术选型记录的 T-22 至 T-28）。图表留到 M3 报表的第一个 feature 再定（Q-39）。
