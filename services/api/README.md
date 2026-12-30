# 接口服务

家庭财务管理系统的服务端接口服务，为 Web 前端提供接口。Java 21、Spring Boot 4.1，按 DDD（领域驱动设计）组织（[技术选型记录](../../docs/technical/技术选型记录.md)的 T-02、T-12）。

## 职责

- **实现业务规则**：记账口径、余额和还款计划的计算、报表统计、提醒的触发等。
- **校验权限和数据隔离**：任何数据都必须归属于一个账本，个人账本只有本人可见。
- **存储数据**：数据模型依据功能规格总览第 3 章的领域模型，物理表结构在技术文档的“数据模型”里设计。
- **提供接口**：接口的定义在技术文档的“接口契约”里维护。

## 开始开发

前置条件：Java 21（Gradle 的工具链会用它编译和运行，不用单独安装 Gradle）；Docker，跑连接数据库的测试时用。

1. 启动数据库，监听本机的 5433：`docker compose -f deploy/compose.dev.yaml up -d`
2. 启动服务：`cd services/api && ./gradlew bootRun`，监听 8080。
3. 验证：<http://localhost:8080/api/v1/health> 返回 `{"status":"ok","service":"api","version":"0.0.1"}`。

本机开发默认激活 `local` 配置：接口文档开着，并且不要登录就能看，地址是 <http://localhost:8080/swagger-ui.html>；日志的级别是 DEBUG。

### 配置

随环境变化的值通过环境变量传入，下面是本机开发的默认值。三个环境的差异见[部署架构](../../docs/technical/部署架构.md)第 11 章。

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5433/familyfinance` | 数据库的地址 |
| `DB_USERNAME` | `familyfinance` | 数据库的账号 |
| `DB_PASSWORD` | `familyfinance` | 数据库的密码。本机开发随意，测试环境放在服务器的 `.env` 里 |
| `DB_POOL_MAX_SIZE` | `10` | 连接池的大小 |
| `SPRING_PROFILES_ACTIVE` | `local` | 配置的名字：`local`、`test` |
| `REGISTRATION_INVITE_CODE` | `local-dev-invite-code` | 注册的邀请码。`local` 有默认值；`test` 配置下必须由环境变量提供，没有它服务起不来 |
| `APP_EXCHANGE_PROVIDER` | `frankfurter` | 汇率数据源（F-005）：`frankfurter` 是真实的 Frankfurter 服务（免密钥），`fixed` 是代码内置固定表的替身，集成测试和持续集成的整套环境用它 |
| `FIELD_ENCRYPTION_KEY` | （`local` 配置里有公开的假值） | 字段加密的密钥（F-006）：Base64 编码的 32 字节。`local` 的假值写在 `application-local.yml`、只用于本机；`test` 配置下必须由环境变量提供，没有它服务起不来 |
| `FIELD_ENCRYPTION_KEY_VERSION` | `1` | 字段加密密钥的版本号（F-006），轮换时递增 |
| `APP_SMS_PROVIDER` | `fixed` | 短信网关的来源（F-006）：`aliyun` 是真实的阿里云短信，`fixed` 是代码内置的替身（同时向测试取码接口供码），集成测试用它 |
| `APP_WECHAT_PROVIDER` | `fixed` | 微信网关的来源（F-006）：`wechat` 是真实的微信开放平台，`fixed` 是替身，集成测试用它 |

配置文件在 `src/main/resources/`：`application.yml` 是三个环境共用的，`application-local.yml` 和 `application-test.yml` 是各自差异的部分。接口文档只在 `local` 和 `test` 下开启；`local` 下公开，`test` 下要登录。

### 常用的命令

| 命令 | 作用 |
|---|---|
| `./gradlew bootRun` | 本机运行 |
| `./gradlew test` | 全部的测试 |
| `./gradlew check` | 提交之前要跑的：格式（Spotless）、静态检查（Checkstyle）、测试、架构规则、覆盖率的底线。持续集成跑的就是它 |
| `./gradlew spotlessApply` | 自动格式化 |
| `./gradlew check jacocoTestReport` | 上一条，加上覆盖率的报告，报告在 `build/reports/jacoco/test/html` |
| `./gradlew exportOpenApi` | 重新导出接口的契约文件：只跑 `OpenApiContractTest` 并带系统属性，把 `/v3/api-docs` 的结果写进 `openapi.json`。接口变了先导出、再提交；不导出的话 `check` 里的契约测试会失败 |
| `./gradlew bootJar` | 打出可执行的 jar：`build/libs/family-finance-api.jar` |

macOS 上用 colima 时，跑测试前要先告诉 Testcontainers Docker 的地址，见[部署](../../deploy/README.md)的 2.3 节。

依赖的版本锁定在 `gradle.lockfile`（纳入版本管理）：锁文件和依赖的解析结果不一致时构建直接失败。升级依赖、或者改了构建脚本里激活锁定的配置之后，用 `./gradlew dependencies --write-locks` 重新生成，并确认 `compileClasspath`、`runtimeClasspath`、`annotationProcessor` 三个配置的条目都在（只跑 `check` 不会解析运行时的配置，漏了它构建不会报错，但漏洞扫描会漏掉运行时的依赖）；持续集成里用 OSV-Scanner 扫这个文件，有高危及以上的已知漏洞就失败。

## 代码结构

```text
services/api/
├── build.gradle.kts          构建脚本
├── config/checkstyle/        静态检查的规则
├── Dockerfile                镜像的构建，见[部署](../../deploy/README.md)
└── src/
    ├── main/
    │   ├── java/io/github/cwowhappy/familyfinance/
    │   │   ├── FamilyFinanceApplication.java   启动类
    │   │   ├── config/          Spring 的配置类：安全、领域服务的装配、定时任务、接口文档、运维命令的入口
    │   │   ├── shared/          共享内核，所有模块都可以用（见下）
    │   │   ├── account/         用户、会话、审计日志：注册、登录、退出、修改密码、运维命令重置密码、手机号和微信的绑定与解绑、短信找回密码
    │   │   ├── ledger/          账本、启用的币种、当前选中的账本；账本访问权限的判定（家庭账本的角色经端口问 `family`）
    │   │   ├── family/          家庭、成员关系、邀请、成员档案：家庭的创建和管理（成员、转让、解散）、邀请的生成和接受、成员档案的管理
    │   │   ├── bookkeeping/     资金账户、交易、分类、标签：账户和记账的接口、分类的管理（新增、编辑、隐藏、合并、删除）、标签的管理、流水的条件查找、余额的计算、记账的默认值、预置分类的种子表和复制、幂等键、清除已删除交易和过期幂等键的定时任务
    │   │   ├── currency/        多币种：币种的字典和清单接口、按代码取小数位，汇率表（全局字典）、按日期取汇率和交叉汇率，出网的汇率网关（Frankfurter 的真实实现和测试用的固定表替身）、每天 08:30（上海时间）更新汇率的定时任务
    │   │   └── <模块>/          其余的业务模块随 feature 增加
    │   └── resources/
    │       ├── application*.yml
    │       ├── logback-spring.xml
    │       └── db/migration/    Flyway 的迁移
    └── test/
        ├── java/…
        │   ├── architecture/    架构规则和它的测试
        │   ├── sample/          一个按 DDD 写的样例模块，写业务模块时照着它
        │   ├── shared/api/      只在测试里用的接口，用来验证参数校验和错误的响应
        │   └── support/         集成测试的公共部分
        └── resources/db/migration/test/   只在测试里用的迁移
```

### 模块和分层

业务模块是限界上下文，每个模块四个包，依赖的方向是 `api` → `application` → `domain` ← `infrastructure`（[总体架构](../../docs/technical/总体架构.md)第 3 章、[代码规范](../../standards/代码规范.md)第 3 章）。模块之间只通过对方 `application` 层公开的服务协作。

`shared` 是共享内核，不是业务模块，目前有四部分：

| 包 | 放什么 |
|---|---|
| `shared/domain` | 领域层的公共部分：金额的值对象 `Money`，领域异常的基类和错误码，UUIDv7 标识的生成器 `UuidV7Generator`，业务日期的时区和“今天” `BusinessDates`（F-004 起），字段加密的端口 `FieldCipher`（F-006 起） |
| `shared/api` | 接口层的公共部分：健康检查的接口、统一的错误处理、请求标识和请求日志、登录失败和没有权限时的响应、跨站请求伪造的过滤器 `SameOriginRequestFilter`、取当前用户的 `CurrentUser` 和它的参数解析器、从请求里读客户端信息的 `ClientRequests`（F-004 起从 `account` 挪过来） |
| `shared/application` | `ClientRequests.of` 返回的 `ClientInfo`（和 `ClientRequests` 一起挪的）、字段加密的配置 `FieldEncryptionProperties`（F-006 起） |
| `shared/infrastructure` | 各模块共用的技术实现（F-006 起）：字段加密的实现 `AesGcmFieldCipher`、日志里手机号掩码的转换规则 `MaskingMessageConverter` |

`shared/infrastructure` 只放各模块共用的技术实现，不碰数据库和业务的外部接口（共享内核里也没有需要编排的用例，`shared/application` 里只有上面那两个类型）。

`config` 放 Spring 的配置类，负责把各处的组件装配起来，不写业务。

### 已经就位的

- **健康检查**：`GET /api/v1/health` 是公开的；`/actuator/health/**` 只在容器网络里能访问。
- **统一的错误处理**：异常在 `GlobalExceptionHandler` 里转换成统一的格式，接口不自己拼错误的响应（[接口设计](../../standards/接口设计.md)第 5 章）。
- **请求标识和请求日志**：每个请求带一个 `X-Request-Id`，写进这条请求的每一条日志。
- **默认拒绝**：除了公开的路径（健康检查、注册、登录、退出登录、找回密码的两条、微信授权的回调），都要认证。登录已由 F-001 在 `account` 模块实现：会话由 Cookie `ffm_session` 携带，没有登录的请求返回 401；处在“必须先改密码”状态的用户只放行查看自己、修改密码和退出登录。
- **跨站请求伪造的防护**：`shared/api` 的 `SameOriginRequestFilter` 在认证之前做同源的校验，写接口只接受 JSON，不用 Spring 的 CSRF 令牌。
- **金额的值对象** `Money`：一律用 `BigDecimal`；折算只有 `multiply` 一条路，小数位由调用方按目标币种传入（本位币金额按本位币的小数位），一律四舍五入（`HALF_UP`）。
- **JSON 的约定**：小数（`BigDecimal`）在响应里一律是十进制的字符串，例如 `"1234.56"`，不用 JSON 的数字（接口设计 2.2 节）。配置在 `config/JsonConfig`，DTO 里不用逐个字段加注解。
- **数据库的迁移**：表结构只由 Flyway 创建，Hibernate 只做核对。

## 测试

测试按包组织，和主代码的目录对应，`./gradlew test` 全跑。按目录看（每行举代表性的例子，不逐个列）：

| 目录 | 测什么 |
|---|---|
| `<模块>/…IntegrationTest` | 各模块接口的用例：参数校验、业务规则的错误、越权。例如 `account/LoginIntegrationTest`、`ledger/LedgerEndpointsIntegrationTest` |
| `<模块>/application/…Test`、`<模块>/domain/…Test` | 应用服务（依赖用替身）和聚合的单元测试。例如 `account/application/AuthServiceTest`、`account/domain/UserTest` |
| `<模块>/infrastructure/…Test` | 基础设施实现的行为。例如 `account/infrastructure/ratelimit/InProcessRateLimiterTest` |
| `<模块>/…MigrationTest`、`schema/` | 迁移：表、约束、预置数据按设计建出来。例如 `account/UsersMigrationTest`、`schema/SchemaMatchesDesignMigrationTest` |
| `shared/api/` | 接口层的公共部分：统一的错误格式（`GlobalExceptionHandlerTest`）、公开的路径和默认拒绝（`ApiEndpointsIntegrationTest`）、跨站的过滤器（`SameOriginRequestFilterTest`）、OpenAPI 契约的比对（`OpenApiContractTest`） |
| `shared/domain/model/` | 金额的计算（`MoneyTest`），纯单元测试 |
| `architecture/` | 架构规则：主代码遵守规则（`ArchitectureTest`）；规则本身拦得住故意违规的类（`ArchitectureRulesTest`） |
| `sample/` | 按 DDD 写的样例模块，含迁移、聚合保存和读取的集成测试 |
| `config/`、`support/` | 运维命令的安静模式（`OperatorCommandEnvironmentPostProcessorTest`）；集成测试的公共支撑，不是测试 |

连接数据库的测试用 Testcontainers 起一个临时的 PostgreSQL 18，测试结束就销毁（[测试规范](../../standards/测试规范.md)第 3 章）。整个测试进程共用这一个容器。

覆盖率的底线：领域层里计算类的分支覆盖率不低于 90%，`./gradlew check` 会验证。

### 写业务模块时照着 `sample`

`src/test/…/sample` 是一个完整的样例，只在测试里用：

- `domain/SampleItem`：聚合根。不变量在它自己的方法里检查（已归档的不能再归档）；主键是 UUIDv7。样例仍由 Hibernate 的 `@UuidGenerator` 在保存时生成，业务聚合不一样：标识在构造时由 `shared/domain` 的 `UuidV7Generator` 生成、应用赋值，不靠 Hibernate（见[数据模型](../../docs/technical/数据模型.md)3.5 节）。
- `domain/SampleItemRepository`：仓储的接口，定义在领域层。
- `infrastructure/persistence/SampleItemRepositoryImpl`：仓储的实现。Spring Data 的接口 `JpaSampleItems` 只在这一层内部使用。
- 聚合里不存时钟：创建时间和修改时间由调用方传入（工厂和修改方法都带 `now`，应用服务取 `Instant.now(clock)`），不在 `@PrePersist`、`@PreUpdate`、`@PostLoad` 里取时间（F-002 起的写法；业务聚合的 `@PrePersist`、`@PostLoad` 只补“已保存”的标记，完整的例子看 `bookkeeping/domain/Account`）。
- 应用里的 `Clock` 在 `config/DomainConfig` 里截断到微秒（`MicrosecondClock`），注入到哪一层用的都是它。数据库的时间戳（`timestamptz`）只存到微秒，而 Linux 上的系统时钟精确到纳秒；不截断的话，同一个时间读出来会和保存时差不到 1 微秒，这样的测试在本机的 Mac 上通过、在持续集成上失败。

架构规则在 `architecture/ArchitectureRules`，来自代码规范第 3 章。改了规则，`ArchitectureTest` 和 `ArchitectureRulesTest` 会一起提醒。

## 功能范围

13 个模块的规则主要由本服务实现，逐个模块读对应的规格：

| 模块 | 服务端的职责 | 规格文档 |
|---|---|---|
| 01 账号、家庭与账本 | 账号、家庭、成员和账本的接口；账本的权限校验；手机号和微信的绑定、找回密码 | [01-账号家庭与账本](../../docs/product/specs/01-账号家庭与账本.md) |
| 02 收支管理 | 交易的保存、修改和删除；余额的同步更新；分类和标签 | [02-收支管理](../../docs/product/specs/02-收支管理.md) |
| 03 资金账户 | 账户和余额的计算 | [03-资金账户](../../docs/product/specs/03-资金账户.md) |
| 04 多币种 | 汇率的获取、折算、汇兑损益 | [04-多币种](../../docs/product/specs/04-多币种.md) |
| 05 资产管理 | 资产和估值、公积金养老金账户的出入金、借出款 | [05-资产管理](../../docs/product/specs/05-资产管理.md) |
| 06 负债管理 | 贷款和还款计划、信用卡账单、借入款 | [06-负债管理](../../docs/product/specs/06-负债管理.md) |
| 07 保险管理 | 保单、缴费计划、保障缺口分析 | [07-保险管理](../../docs/product/specs/07-保险管理.md) |
| 08 资产收益与被动收入 | 收益计划和期次、覆盖率的计算 | [08-资产收益与被动收入](../../docs/product/specs/08-资产收益与被动收入.md) |
| 09 报表与分析 | 报表的统计、净资产快照、导出 | [09-报表与分析](../../docs/product/specs/09-报表与分析.md) |
| 10 数据导入 | 导入文件的解析、自动分类、重复检测 | [10-数据导入](../../docs/product/specs/10-数据导入.md) |
| 11 提醒与通知 | 提醒的触发 | [11-提醒与通知](../../docs/product/specs/11-提醒与通知.md) |
| 12 安全与隐私 | 数据隔离、认证与授权、加密、导出与注销 | [12-安全与隐私](../../docs/product/specs/12-安全与隐私.md) |
| 13 通用与设置 | 账本设置、分类和标签的管理、意见反馈 | [13-通用与设置](../../docs/product/specs/13-通用与设置.md) |

模块 11 的送达方式（Web 通知、邮件、短信）和模块 12 里 App 专属的规则（应用锁等）怎么处理，等产品文档同步时再定，见[问题与澄清记录](../../docs/product/问题与澄清记录.md)的 Q-30。

## 关联文档

- 需求：[用户故事与操作流程](../../docs/product/用户故事与操作流程.md)
- 全局规则：[功能规格总览](../../docs/product/specs/00-总览.md)的第 3、4 章
- 技术文档：[总体架构、数据模型、接口契约等](../../docs/technical/README.md)
- 规范：[代码规范、接口设计、数据库规范、测试规范等](../../standards/README.md)
- 部署和日常操作：[部署](../../deploy/README.md)
- 上级目录：[服务端](../README.md)
