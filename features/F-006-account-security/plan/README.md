# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.3 |
| 日期 | 2026-12-30 |
| 状态 | 已通过（2026-12-29；执行期更正随文档同步记入修订记录） |
| 依据 | 技术设计 v0.2、测试用例 v0.2 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。依据的需求规格（v0.1）、技术设计（v0.2）、决策记录（v0.2）和测试用例（v0.2）都已通过（2026-12-29，技术设计与决策记录的执行期更正见它们各自的修订记录）：四个产品规则（找回密码的入口、绑定微信在 M1 的范围、绑微信要不要先绑手机号、覆盖率门槛的数值，需求规格第 3 章第 1、3、5、6 条）产品负责人 2026-12-29 已逐个确认、都按推荐项；打磨项里随需求评审问的两件（F-003 遗留第 10 条、F-004 遗留第 4 条，需求第 43 条）也已确认、都按推荐项（决策 16 与设计 4.5、4.6 节），结论记在需求规格第 3 章补充说明，计划和任务照已确认的结论写。评审有变化时计划和任务跟着改。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：账号安全页里绑定和解绑手机号（短信验证码）、绑定和解绑微信（开放平台扫码授权）；用短信验证码找回密码；手机号在库里是 AES-256-GCM 的密文加盲索引，明文只对本人出现；同源校验按 `Host` 比较、镜像有不是 `local` 的缺省配置、昵称按码点计数这几件前面留下的加固做掉；M1 收尾：完成标志逐条回归、领域层之外定下覆盖率门槛、遗留清零、里程碑关闭。

**做法**：接口服务先打底子（`PhoneNumber` 值对象、`FieldCipher` 与盲索引、日志掩码、`users` 的新列），再验证码的域（聚合、表、短信网关的两个实现、只在替身下装配的取码接口、清理任务），然后审计的五个动作和手机号的绑定解绑、微信的绑定解绑、找回密码的两个公开接口，最后加固三件加服务端的顺手改、覆盖率门槛和接口服务收尾。前端先改账号安全页（手机号、微信两项和当前用户的新字段），再重写忘记密码页为三步找回，然后处理前面 feature 留下的前端打磨项，最后端到端一条、文档和收尾。每个任务结束时两个代码库的检查都是绿的。

**技术栈**：不变（Java 21、Spring Boot 4.1.4、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、Ant Design 6.7.5、Vitest、Playwright）。服务端加一个运行时依赖：阿里云短信的 Java SDK `com.aliyun:dysmsapi20170525:5.1.0`（版本不受 Spring Boot 的 BOM 管理，照 Bouncy Castle 的先例自己写；决策 09），坐标锁进 `gradle.lockfile`（`./gradlew dependencies --write-locks`，三个参与锁定的配置都要更新），PR 描述里写明用途和传递依赖（6 个 `com.aliyun:*` 模块）。微信不引 SDK，用 spring-web 自带的 `RestClient`（决策 09）。测试不引 WireMock、MockWebServer：微信适配器用 spring-test 的 `MockRestServiceServer`，阿里云适配器收在窄接口后面只测映射与翻译。前端加一个直接依赖：`dayjs@1.11.23`（antd 6.7.5 的传递依赖提为直接依赖——页面的日期控件直接用它构造和格式化值，版本与锁文件现值一致；决策 16，`pnpm install` 后 `pnpm-lock.yaml` 跟着变）。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)，下文用"VC-I05""BND-I13""RST-I07""ENC-U08""HRD-U01""WEB-U71""E2E-24""MAN-42"这样的编号指它们。

## 1. 全局约束

每个任务的要求都包含这一节。[F-001 的计划](../../../features/F-001-sign-in-and-ledger/plan/README.md)第 1 节到 [F-005 的计划](../../F-005-multi-currency/plan/README.md)第 1 节里仍然有效的约束照抄适用，执行每个任务前先读那五节。仍然要用到、容易漏的几条：本机的 Docker 走 colima，连接数据库的测试先导出 `DOCKER_HOST` 和 `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`（值见 F-001 计划第 1 节）；开发库是 5433 端口的 `familyfinance`；生成的 `src/lib/api/types.gen.ts` 不格式化、不检查；`pnpm audit` 要加 `--registry=https://registry.npmjs.org`。下面只写 F-006 新增或不同的地方。

**分支与提交**：两个代码库都在分支 `feature/f-006-account-security` 上做；脚注写 `Refs: #18` 和 `Feature: F-006`。

**术语**：手机号的值对象是 `PhoneNumber`，验证码聚合是 `VerificationCode`（用途枚举 `VerificationCodePurpose`），微信授权状态聚合是 `WechatAuthState`，都放 `account/domain`。错误码不新建枚举：`AccountErrorCode` 接着现有的 8 个取值往下排，加设计 2.5 节的 11 个，前缀照旧 `ACC`、一律 422；每个码一个领域异常类，照现有七个异常类的写法。微信授权回调和重定向的取值是 `wechat=bound|taken|failed` 三个（决策 07：`taken` 是"这个微信已被其它账号使用"的专用文案）。

**模块依赖的方向**（`ArchitectureRules` 强制，写每个应用服务之前先画出它依赖的 bean 核一遍没有构造注入的环）：

- 字段加密的端口 `FieldCipher` 在 `shared/domain`（纯 JDK 签名，领域层禁框架），实现 `AesGcmFieldCipher` 在新包 `shared/infrastructure`；`ArchitectureRules` 的 `INFRASTRUCTURE` 通配是 `ROOT + "..infrastructure.."`，新包自动被"应用层里没有基础设施的细节""接口层不依赖基础设施层和配置"两条规则覆盖，规则文件不改（核过规则定义）。
- `shared` 不依赖任何模块；`account` 不依赖别的业务模块（九条新接口全在 `account` 域内）；测试取码接口依赖应用层的 `SentSmsCodes` 接口而不是基础设施的 `FixedSmsGateway`，为的是不碰"接口层不依赖基础设施层"的规则。
- 网关接口在 `account/domain`（`SmsGateway`、`WechatGateway`），实现放 `account/infrastructure/client`（新包），照 `PasswordHashGateway`、`LoginFailureGateway` 的先例。

**验证码和绑定的次序**（设计 1.5、1.6 节）：验证码的校验（`matches`，错则 `recordFailedAttempt`）和解绑的当前口令校验都在落库事务边界之外完成并各自独立提交；落库事务（`UserService.applyPhoneBinding` 等，`@Transactional` 只写在 application 层）只装"原子消费验证码 + 改聚合 + 审计"。失败计数若和落库同事务，输错会随异常回滚，"错 5 次作废"永不生效——这是集成测试 BND-I11 成立的前提。仓储写操作照现有做法用 `TransactionTemplate` 包自己的写；消费和计数是单条 `UPDATE`（照 `JpaSessions` 的 `@Modifying` 先例），并发下不靠"读出来改回去"。

**找回密码的次序**（设计 1.5 节，决策 02）：提交重置先过口令规则（`PasswordPolicyDomainService.validate`，"不能和用户名相同"那条用请求里的 `username`），再查用户；用户名不存在或没绑定不提前返回，照常走到验证码校验、统一 `ACC_VERIFICATION_CODE_INVALID`——弱口令的错误对存在与不存在的用户名一视同仁（RST-I07 的①②钉住）。发码对"用户名不存在/格式不合法/没绑定"返回同一个形状（`phoneMasked = null`），不发短信、不写验证码行、不记审计（设计 5.5 节：审计只落在提交接口的成功与失败上，发码没有记录方法）。短信发送在落库事务提交之后（出网不在事务里），失败删掉刚插的验证码行再抛 `ACC_SMS_SEND_FAILED`，让用户立刻可重试。

**出网不在事务里**（代码规范 3.8 第 4 条）：`SmsGateway.send`、`WechatGateway.exchangeOpenid` 都在一切事务之外；微信回调先原子消费 `state` 再换 openid；失败记 WARN 靠用户重试，唯一的补偿是发码失败删验证码行。

**替身与三个环境**（决策 08；设计 5.2、5.3 节）：`app.sms.provider`（`aliyun`/`fixed`）、`app.wechat.provider`（`wechat`/`fixed`）按配置装配；**缺省 `fixed` 显式写进三个 profile 共用的 application.yml**——`@ConditionalOnProperty` 读的是 Environment，record 字段的默认值它看不见。`local`、`test` 不显式给就落 `fixed`（集成测试全部 `@IntegrationTest`，自带 `@ActiveProfiles("test")`，`AbstractIntegrationTest` 不改）；`.env.ci` 显式 `fixed`（与缺省同值，为了和测试服务器的显式真实值对照）；测试服务器的 `.env` 显式 `aliyun`/`wechat`（compose 透传，照 F-005 的 `APP_EXCHANGE_PROVIDER` 那一行）；生产不得运行 `test` 配置。`GET /api/v1/test/sms/latest-code` 只在 `fixed` 装配时存在（`aliyun` 装配时 404），替身不持久：`FixedSmsGateway` 的内存表随进程重启清空。

**环境变量与配置键**（设计 5.2 节）：六个环境变量不是属性名的宽松形式，走 application.yml 的占位符进属性（照 `invite-code: ${REGISTRATION_INVITE_CODE:…}` 的先例，**缺省不能省**，否则环境变量没设时上下文起不来）：`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`、`ALIYUN_SMS_ACCESS_KEY_ID`、`ALIYUN_SMS_ACCESS_KEY_SECRET`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`。其余新键（两个 provider、`APP_SMS_ENDPOINT`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE`、`APP_WECHAT_PUBLIC_BASE_URL`、三个限流阈值）走宽松绑定。三个新限流阈值显式写进 application.yml 默认 10（构造绑定的 record，配置文件里不写就没有值，F-004 的先例）。compose 的透传行照限流那三行的写法：两个 provider 用 `${VAR:-fixed}`，`FIELD_ENCRYPTION_KEY` 用必填写法 `${FIELD_ENCRYPTION_KEY:?…}`（照 `REGISTRATION_INVITE_CODE` 那一行），其余裸 `${VAR}`。

**接口边缘**（设计 2.1、2.2、2.5 节）：`ACC_` 开头的 11 个新错误码一律 422；手机号格式不对不设业务码，请求对象上的 `@Pattern` 拦下后是 `VALIDATION_FAILED` 加明细 `{field: "phone", code: "INVALID_FORMAT", message: "请输入正确的手机号"}`（绑定提交的 `code` 字段也加 6 位数字的 `@Pattern`，设计 2.2 节）；参数校验明细列全所有违例；请求对象里可选的布尔用包装的 `Boolean`；`UserResponse` 的三个新字段全部标 `requiredMode = REQUIRED`、可空的加 `nullable = true`（不标的话前端生成的类型全是可选的）；`phoneMasked` 为空是正常分支（200）。公开路径加三条：`/api/v1/auth/password-reset/code`、`/api/v1/auth/password-reset`、`/api/v1/auth/wechat/callback`，常量放在对应控制器上（照 `AuthController.PATH_REGISTER` 的写法）；处在"必须先改密码"状态的用户对它们照旧 403（`PasswordChangeRequiredFilter` 的放行清单不动）。解绑用动作子路径 `POST …/unbind`（决策 15），成功 200 带更新后的 `UserResponse`，不用 204。九条新接口都不要求 `Idempotency-Key`（不改资金；重复提交要么幂等、要么是明确的错误，照 `FamilyController` 对家庭写接口的既有注释口径）。

**安全**（需求第 36、37 条；安全与隐私规范第 6 章）：手机号明文只出现在本人接口（`GET /users/me` 与账号安全页）；审计的 `target` 用 `PhoneNumber.masked()` 的掩码；`PhoneNumber.toString()` 是掩码，日志参数和异常消息里天然不带明文；Logback 的 `MaskingMessageConverter` 把 11 位和 `+86` 开头两种形态再掩一遍；验证码只存每行随机盐的 HMAC-SHA256 散列（决策 01），比较用恒定时间的 `MessageDigest.isEqual`；微信 `state` 只存 SHA-256、10 分钟过期、回调时单语句原子消费（决策 07）；验证码、口令、密钥不进日志的既有纪律照旧——`FixedSmsGateway` 的 WARN 不打验证码的值，取码接口的响应里才有它。

**写死清单的测试**：加一类东西之前先找写死清单的测试，逐个对着代码核过，会因为这个 feature 变的和落点：

- `SchemaMatchesDesignMigrationTest` 与 `expected-columns.csv`、`expected-indexes.csv`：Task 1（`users` 加 5 列、2 条唯一索引，张数不变）、Task 2（张数加一——F-005 合并后的十八张改十九张、`fk_verification_codes_user_id`、`verification_codes` 的 11 列与 4 条索引）、Task 4（十九张改二十张、`fk_wechat_auth_states_user_id`、`wechat_auth_states` 的 7 列与 4 条索引）。
- `OpenApiContractTest`（`FEATURE_ENDPOINTS` 现值 54；`@DisplayName` 里的数量，"不得有 `/api/v1/test/` 开头路径"的 `noneMatch`）：Task 2 加测试取码一条（现值加 1；`noneMatch` 改成精确豁免 `TestSmsController.PATH`）、Task 3 加三条（加 3）、Task 4 加三条（加 3）、Task 5 加两条（加 2，共加 9）；Task 7 最后核一遍。
- `AuditActionsMigrationTest`（`LEGAL_ACTIONS` 现值 11）：Task 3 加 5 个变 16，总数断言、用例名和 `@DisplayName` 里的数量说法一起改（照 `V0015` 放宽时该测试跟着改的先例）。
- `TransactionsMigrationTest`：不变（F-005 已把它改写成不易破的写法；本 feature 不动 `transactions` 的迁移——核过迁移目录到 `V0015`）。
- `ArchitectureRules`：不改（新包 `shared.infrastructure`、`account.infrastructure.client`、`account.infrastructure.ratelimit` 都落在现有通配里）；每个任务的全量检查会核。
- `application.yml`：Task 1（`app.security.field-encryption.*`）、Task 2（`app.retention.verification-code-days`、`app.sms.*`）、Task 3（`account-action-per-minute`）、Task 4（`app.wechat.*`）、Task 5（两个 `password-reset-*-per-minute`）；`application-local.yml`、`application-test.yml`、`support/IntegrationTest.java` 的 `@TestPropertySource` 在 Task 1。
- 前端：`types.gen.ts`（`pnpm gen:api`）Task 8；`UserMenu.test.tsx` Task 8；共享的 `features/app-shell/test-fixtures.ts` 的 `aUser()`（十余个页面测试从这里导入）、`LoginForm.test.tsx` 和 `lib/auth.test.ts` 的本地夹具、其它现造用户对象的测试文件 Task 8（生成后按类型报错逐个补三个缺省值）；`ForgotPasswordForm.test.tsx` Task 9。`AppShell.test.tsx`、`LedgerOverview.test.tsx` 核过不变（导航项不加不改，首页无新内容）。
- `ci.yml` 的注册预算注释与限流、`playwright.config.ts` 的注释、各 spec 文件头、`deploy/.env.ci` 的键：Task 11；`ci.yml` 里"不带 Origin"的注释随同源校验的行为更新，在 Task 6。
- `deploy/compose.yaml`：Task 1（`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`）、Task 2（`APP_SMS_PROVIDER`、`ALIYUN_SMS_ACCESS_KEY_ID/SECRET`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE`）、Task 4（`APP_WECHAT_PROVIDER`、`APP_WECHAT_PUBLIC_BASE_URL`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`）；`deploy/.env.example` 的键名清单在 Task 12 随文档同步补（设计第 6 章第一张表）。

**接口文档和契约清单**：每加完一组接口就 `./gradlew exportOpenApi` 重新导出 `services/api/openapi.json`、更新 `OpenApiContractTest` 的清单，不等到收尾（F-003 执行时的教训）；`git diff services/api/openapi.json` 核对只有 F-006 的东西。前端每个用到新类型的前端任务自己跑 `pnpm gen:api`。

**地址栏的参数**：这次新增的只有微信回调带回的 `?wechat=bound|taken|failed`，账号安全页读它、显示后 `router.replace` 清掉（客户端组件里读，不进 `query-params.ts` 的站内筛选参数体系）；已有的读法照旧只在 `src/lib/query-params.ts` 一处。

**服务端组件和客户端组件的边界**（F-003 计划第 1 节照旧）：账号安全页的页面是服务端组件（`requireUser` 取 `/users/me`），手机号、微信表单和解绑对话框、`?wechat=` 提示条是客户端组件（`useSearchParams` 是客户端钩子，服务端组件拿不到）；被服务端页面直接引用、用了 antd 的组件逐个标 `"use client"`。每个前端任务收尾时在真实运行的应用里把新页面或改过的页面打开一遍：账号安全页的未绑定、已绑定手机号、已绑定微信三种状态和 `?wechat=` 的三种提示（`taken`、`failed` 要手工拼查询参数打开），忘记密码页的三步，只启用人民币的账本的首页。

**端到端的注册预算**（设计 5.9 节；预算没有单独的决策，决策 10 的“影响”里引了 5.9 节）：新的 `account-security.spec.ts` 是一个串行分组、一条用例、`beforeAll` 经接口注册 1 个账号，**不标 `@smoke`**（找回密码不在里程碑完成标志的流程清单里），PR 不受影响（基线是 F-005 合并后的现值：PR 冒烟 12、最坏 21，执行时对着 `ci.yml` 的注释核）。全量正常 15 + 1 = 16 次；全量最坏 37 + 2 × 1 = 39 次，对注册限流（F-005 调到的 40）只留 1 的余量——**阈值调到 45**（留 6）。61 秒的等待不增注册次数，只影响全量那一次的时长；`ci.yml` 注释里另记一句（设计 5.9 节）。推算数在 Task 11 用一次故意失败的运行核对之后才定稿注释（F-004 Task 17 的先例）。

**时间**：时间戳一律从注入的 `Clock` 取；新写的测试里不出现 `Instant.now()`、`LocalDate.now()`、`System.currentTimeMillis()`，收尾时搜一遍。集成测试控制时间用 `support/TestClock`（`@Import(TestClockConfig.class)`，用例之间 `reset()`）；涉及 60 秒窗口和每日配额的用例之间拨过一个窗口；"每天"按 `Asia/Shanghai` 的自然日算（`shared/domain` 的 `BusinessDates`）。定时任务的时区显式写 `Asia/Shanghai`。

**不动的东西**：`currency`、`sample`、`report`、`debt`、`asset`、`insurance`、`income`、`dataimport`、`ledger`、`family` 的主代码不动（它的两个服务经 `UserService.listByIds` 取用户名和昵称，“看别人”的映射不填 `phone`这件事在 `account` 侧的 `listByIds` 里做，单元用例 ENC-U09 也落在 `account`）；`bookkeeping` 的服务端只动打磨项点名的一处（流水列表 `page` 的上限）——跨账本详情的 404 是前端详情页的处理、接口的 status 不动（产品负责人 2026-12-29 已确认，设计 4.6 节）；`shared/api` 只动 `SameOriginRequestFilter`（决策 11）和 `RestAuthenticationEntryPoint`（F-002 遗留 15）；`AuthController` 不动（设计 1.8）。F-001 到 F-005 已有的行为不变，除了需求写明的几处：`GET /users/me` 多三个字段、公开路径多三条、同源校验的比较方式、昵称的计数口径、`ci.yml` 里"准备重置密码账号"一步可以带 `Origin`。已合并的迁移不改、只追加；迁移从 `V0021` 起（F-005 已用掉 `V0016` 到 `V0020`）。

## 2. 重点关注

规格隐含、但容易漏测的情形。每一项都挂到了负责它的任务和用例上。

1. 绑定路径的失败计数不能随事务回滚：`recordFailedAttempt` 在落库事务外独立提交，连错 5 次后第 6 次（正确码）报 `ACC_VERIFICATION_CODE_REVOKED`——绑定和找回两条路径都要成立。BND-I11、RST-I08，Task 3、5。
2. 提交重置密码的防枚举次序：口令规则在查用户之前，不存在的用户名 + 弱口令也是 `ACC_PASSWORD_WEAK`，不存在的用户名 + 合规口令统一 `ACC_VERIFICATION_CODE_INVALID`；此时验证码未消费、不作废。RST-I07、RST-U02、RST-I09，Task 5。
3. 审计约束的基数：`V0023` 按现有的 11 个（`V0020` 加了 `LEDGER_SETTINGS_CHANGED`）加本 feature 的 5 个重建同名约束，共 16 个；动手前对着 `AuditAction` 的实际取值复核（`LEGAL_ACTIONS` 的清单就是对照物）。`AuditActionsMigrationTest`，Task 3。
4. `wechat_auth_states.user_id` 的外键索引 `ix_wechat_auth_states_user_id`（数据库规范 6.1 第 1 条）：漏了 `SchemaMatchesDesignMigrationTest.foreignKeyColumnsAreIndexed` 直接红。BND-D02，Task 4。
5. 六个环境变量走 application.yml 的占位符、缺省不能省：`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`、`ALIYUN_SMS_ACCESS_KEY_ID/SECRET`、`WECHAT_APP_ID/SECRET` 宽松绑定绑不上属性名。ENC-U06、ENC-U08、VC-U08，Task 1、2。
6. `@ConditionalOnProperty` 看不见 record 的默认值：两个 provider 的缺省 `fixed` 显式写进 application.yml，`test` 配置不设这两个键，集成测试全部自动落替身。Task 2、4。
7. 测试取码接口只在 `fixed` 下存在：`@ConditionalOnProperty` 挂在控制器类上，`aliyun` 装配时路径 404；契约测试的 `noneMatch` 改成精确豁免这一条，其余 `/api/v1/test/` 路径照旧禁止。VC-U08，Task 2。
8. JPA 属性转换器拿 `FieldCipher`：先试 Spring 的 `BeanContainer`（转换器做成 bean、构造注入），试不通落 `PhoneColumnConverters` 的静态持有者；两种都靠"启动后让转换器实际读写一次"验证。ENC-D01、ENC-D02，Task 1 实现、Task 3 钉行为。
9. 集成测试的密钥经 `IntegrationTest` 的 `@TestPropertySource` 给公开假值（设计 5.2 节，照 `app.registration.invite-code=test-invite` 的先例）；`local` 的假值是设计 5.2 节写明的那串 Base64；`application-test.yml` 给无默认值的 `${FIELD_ENCRYPTION_KEY}`（compose 测试栈由 `.env.ci` 供）。Task 1。
10. 并发绑同一个手机号/微信：配额检查和验证码消费都能过，最后撞 `ux_users_phone_blind_index`、`ux_users_wechat_openid`，翻译成 `ACC_PHONE_TAKEN`/`ACC_WECHAT_TAKEN`——翻译写法照注册并发同一用户名的既有做法，含"不在应用层按约束名甄别"的注释口径，不把事务标成只能回滚。BND-C01、BND-C02，Task 3、4。
11. 并发绑微信的后到者两条路都落 `wechat=taken`（openid 查重先命中、或唯一约束撞了后翻译，设计 1.6、2.2 节）；`state` 的重复回调第二次消费拿 0 行，按 `wechat=failed` 重定向。BND-C02、BND-I14，Task 4。
12. "同一个 code 换两次得到同一个 openid"的派生规则由 `FixedWechatGateway` 的单元测试钉住——集成测试造"已被其它账号使用"靠它：账号 B 的 `state` 配账号 A 用过的 `code`。BND-U06、BND-I15，Task 4。
13. 解绑不动会话（两个浏览器上下文的会话都照旧）；找回成功全部会话失效、不自动登录（响应无 `Set-Cookie`）、`mustChangePassword` 清掉。BND-I10、BND-I16、RST-I10，Task 3、4、5。
14. "必须先改密码"的用户：五条登录态新路径 403、两个公开接口也 403（公开路径不豁免）、`GET /users/me` 照旧放行、取码接口 403。BND-I03、RST-I12，Task 4、5。
15. 手机号明文的出口只有本人接口：`family` 的两个服务经 `UserService.listByIds` 拿“按标识找用户名和昵称”的查找映射，这个“看别人”的映射不填 `phone`（恒 null，ENC-U09 钉住；也不白解密别人的号码）；接口上 ENC-I01 钉住成员列表的响应没有 `phone`、没有明文；审计 `target` 是掩码；`ACC_PHONE_TAKEN` 的响应正文和异常消息无明文；日志掩码盖住 11 位和 E.164 两种形态。ENC-I01、BND-I06、VC-I06、ENC-U05、ENC-U07，Task 1、3。
16. 同源校验按 `Host` 比较后：`Host` 与 `Origin` 对不上照旧 403、`Host` 缺失或解析不出按跨站、带杂质的 `Origin` 照旧拒绝、带 `Sec-Fetch-Site` 的分支不动；`Host` 带非默认端口 `8088` 的同源请求放行（这条钉住加固本身）；`ci.yml`"不带 Origin"的注释随行为更新。HRD-U01，Task 6。
17. 昵称的两道校验：请求对象 `@Size(max = 200)` 只挡超长输入，聚合按码点拦 21 个；现有 21 个"二"的样本期望不变（拦的位置从 `@Size` 挪到聚合，注释跟着改）。HRD-U02、HRD-I01，Task 6。
18. 覆盖率的整体规则加在 Task 7（接口服务收尾）：现状整体行 98.2%、分支 94.6%（2026-12-29 F-004 分支的全量运行），对行 90%、分支 80% 有 8 个点以上余量；新代码的分支由各任务的用例盖住，中途没有别的全量检查点，提前加不会红但也没有意义。若某个任务的全量检查意外掉到线下，回到对应任务补测试，不为数字补没有意义的用例。
19. 端到端绑定发码和找回发码是同一个手机号，60 秒内只能发一次，整套环境没有可拨的时钟——两次发码之间等 61 秒（先 `test.slow()` 放大这一条的超时，再带注释的显式等待——`test.slow()` 本身不是等待），`retries: 1` 重跑时等待照旧生效；找回那一步不点"重发"（重发撞窗口、第二次 422 是正确行为）。E2E-24，Task 11。
20. `.env.ci` 只加五行（两个 provider 的 `fixed`、`APP_WECHAT_PUBLIC_BASE_URL=http://localhost:8088`、CI 假的 `FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION=1`）；三个新限流阈值保持默认 10 不调大——一轮端到端对每个限流器最多 2 次请求，5 倍余量；每用户每天 10 条验证码对最坏两遍 4 条也够。Task 11。
21. 找回发码只发到账号绑定的号码：请求体里没有号码可改，取码接口对没绑定的号码查不到码；`RST-I03` 钉住。Task 5。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | 底子：`PhoneNumber` 值对象、字段加密与盲索引、日志掩码、`users` 的新列（V0021） | `services/api` | `feature/f-006-account-security` | 助手 | 未开始 |
| 2 | 验证码：聚合与表（V0022）、短信网关的两个实现、测试取码接口、清理任务 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | 审计的五个动作（V0023）；手机号的绑定与解绑 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | 微信的绑定与解绑：授权状态（V0024）、网关与回调 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 找回密码的两个公开接口：按地址限流、防枚举的次序 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 加固与服务端的顺手改：同源校验按 `Host`、镜像缺省的配置、昵称按码点 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 覆盖率的整体门槛；接口服务的收尾 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 账号安全页：手机号、微信两项和当前用户的新字段 | `apps/web` | 同上 | 助手 | 未开始 |
| 9 | 忘记密码页的三步找回流程 | `apps/web` | 同上 | 助手 | 未开始 |
| 10 | 前面 feature 留下的前端打磨项 | `apps/web` | 同上 | 助手 | 未开始 |
| 11 | 端到端一条；持续集成的替身键与注册限流 | `apps/web` | 同上 | 助手 | 未开始 |
| 12 | 文档同步 | 文档 | 同上 | 助手 | 未开始 |
| 13 | 收尾：整条分支的评审、执行记录、测试与验收、里程碑关闭、PR | 全部 | 同上 | 助手 | 未开始 |

下面的路径省略前缀：接口服务是 `services/api/src/main/java/io/github/cwowhappy/familyfinance/`（测试把 `main` 换成 `test`），前端是 `apps/web/src/`。

**接口服务的验证命令**：`check` 之前先导出 Docker 的两个环境变量（值在 F-001 计划第 1 节）；同一个工作树同一时间只跑一个 Gradle 进程；输出重定向进文件再看，不用管道（写文件不看管道是既有的纪律）；独立重跑全量用 `cleanTest`，看结果文件的时间戳确认测试真的执行了。

**前端的验证命令**：在 `apps/web` 里 `pnpm gen:api` 之后依次跑 `pnpm format`、`pnpm format:check`、`pnpm lint`、`pnpm typecheck`、`pnpm test`、`pnpm build`、`pnpm gen:api:check`，退出码都是 0。接口服务跑着的时候（本机的整套环境，起法照 F-002 的 Task 15；跑之前停掉自己起在 3000 上的前端服务，配置里 `reuseExistingServer` 会复用它），每个前端任务收尾前在真实运行的应用里把新页面或改过的页面打开一遍：账号安全页的未绑定、已绑定手机号、已绑定微信三种状态和 `?wechat=` 的三种提示，忘记密码页的三步，只启用人民币的账本的首页。

**文档提交之前**：`export LANG=en_US.UTF-8` 后 `python3 scripts/check-docs.py` 四项核对通过。

**和粗想次序的四处不同，理由**：①审计的五个动作和 `V0023` 并进绑定的第一个任务（Task 3）一起落——迁移、枚举、记录方法必须同任务一致（`AuditActionsMigrationTest` 一次改到 16），找回（Task 5）复用其中的 `PASSWORD_RESET_BY_SMS`，粗想把它排在找回那步会拆散这三样；②绑定（Task 3、4）排在找回（Task 5）之前——找回的集成用例要用"已绑定手机号的乙"当夹具，用例表 README 的约定是经"发码 → 取码 → 绑定"的接口流程造乙，绑定不先落地这些用例没有造法；③验证码的配额与日志用例（VC-U05、VC-I01 到 I06）随绑定的发送接口落（Task 3），不随 Task 2——它们压在 `POST /users/me/phone/code` 上，那条接口 Task 3 才有，Task 2 只落聚合、表、网关、取码接口和清理；④设计第 6 章第二张表里服务端的顺手改（springdoc 媒体类型、入口点日志、`page` 上限、IPv6、存量错误响应声明）并进 Task 6，前端打磨项单独 Task 10——粗想的第 ⑤ 步只点了三件加固，第二张表的其余项也要有落点。

## 4. 接口服务

### Task 1：底子：`PhoneNumber` 值对象、字段加密与盲索引、日志掩码、`users` 的新列（V0021）

- **改哪些文件**：
  - 新建 `account/domain/PhoneNumber.java`（record：`of` 只收去空白后整体匹配 `1[3-9]\d{9}` 的 11 位、`ofE164` 只收恰好 `+86` 加 11 位，互相不放宽（设计 1.3 节）；`value()` 返回规范形式；`masked()` 与 `toString()` 同值 `138****5678`；不合形式抛 `IllegalArgumentException`）
  - 新建 `shared/domain/FieldCipher.java`（设计 1.3 节的接口：`encrypt`、`decrypt`、`blindIndex`）、`shared/domain/FieldCryptoException.java`（包装 `AEADBadTagException`，设计 1.3 节；不挂错误码）
  - 新建 `shared/infrastructure/AesGcmFieldCipher.java`（新包：AES-256-GCM、12 字节随机初始向量、128 位认证标签；列格式"版本:初始向量:密文"三段各 Base64；按版本选密钥、版本不在配置里抛 `IllegalStateException`；盲索引键 = HMAC-SHA256(主密钥, "ffm-field-blind-index-v1")，输出 64 个十六进制字符）
  - 新建 `shared/application/FieldEncryptionProperties.java`（`@ConfigurationProperties("app.security.field-encryption")` 的 record 加 `@Validated`，照 `RetentionProperties` 的写法；`key`、`keyVersion`、`previousKeys`；主密钥解不开或不是 32 字节时构造抛 `IllegalStateException`；`previousKeys` 缺组件时构造绑定给空映射还是 null 执行时验证，null 就在 yml 显式给空）
  - 新建 `shared/infrastructure/logging/MaskingMessageConverter.java`（新包 `logging`：正则 `(?<!\d)(\+86)?1[3-9]\d{9}(?!\d)`，保留国家码和前 3 后 4）；修改 `src/main/resources/logback-spring.xml`（`conversionRule` 注册 `maskMsg`，pattern 的 `%msg` 换 `%maskMsg`）
  - 新建 `config/FieldEncryptionConfig.java`（建 `AesGcmFieldCipher` 的 bean、`@EnableConfigurationProperties`，并调 `PhoneColumnConverters.configure(...)`）
  - 新建 `account/infrastructure/persistence/PhoneNumberCipherConverter.java`（`AttributeConverter<PhoneNumber, String>`）、`PhoneColumnConverters.java`（`BeanContainer` 试不通时的静态持有者；实现时先试 Spring 的 `BeanContainer`）
  - 新建 `src/main/resources/db/migration/V0021__add_phone_and_wechat_to_users.sql`（`users` 加 5 列和 `ux_users_phone_blind_index`、`ux_users_wechat_openid` 两条唯一约束，DDL 照设计 3.2 节；文件开头注释写明属于 F-006）
  - 修改 `src/main/resources/application.yml`（`app.security.field-encryption.key: ${FIELD_ENCRYPTION_KEY:}`、`key-version: ${FIELD_ENCRYPTION_KEY_VERSION:1}`）、`application-local.yml`（本机假值 `MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=`）、`application-test.yml`（`${FIELD_ENCRYPTION_KEY}`，无默认值——缺了启动报错，需求第 35 条照注册邀请码的先例）
  - 修改测试侧 `support/IntegrationTest.java`（`@TestPropertySource` 加 `app.security.field-encryption.key=<公开假值>`，设计 5.2 节）
  - 修改写死清单：`schema/SchemaMatchesDesignMigrationTest.java`（张数不变）、`src/test/resources/schema/expected-columns.csv`（`users` 加 `phone_ciphertext`、`phone_blind_index`、`phone_bound_at`、`wechat_openid`、`wechat_bound_at` 5 行，全部 `YES`）、`expected-indexes.csv`（`ux_users_phone_blind_index`、`ux_users_wechat_openid`）
  - 修改 `deploy/compose.yaml`（`FIELD_ENCRYPTION_KEY` 必填透传一行、`FIELD_ENCRYPTION_KEY_VERSION` 一行，写法见全局约束）
  - 测试：新建 `account/domain/PhoneNumberTest.java`、`shared/infrastructure/AesGcmFieldCipherTest.java`、`shared/infrastructure/logging/MaskingMessageConverterTest.java`、`account/infrastructure/persistence/PhoneNumberCipherConverterTest.java`（不起上下文，直接构造转换器喂假 `FieldCipher`）；新建 `account/UsersPhoneWechatConstraintsTest.java`（BND-D01，照 `AuditActionsMigrationTest` 的 JDBC 直插写法）；`FieldEncryptionProperties` 的非法输入用例（ENC-U06）放 `AesGcmFieldCipherTest` 或单独的属性类测试
- **用到的接口**：`RetentionProperties` 的 record 加 `@Validated` 写法、`Username.of` 的值对象形状、`SessionToken` 的"散列进库、`toString` 脱敏"先例、`IntegrationTest` 注解的属性清单。
- **产出的接口**：`FieldCipher.encrypt(String)`/`decrypt(String)`/`blindIndex(String)`；`PhoneNumber.of(String)`/`ofE164(String)`/`value()`/`masked()`；`FieldEncryptionProperties(key, keyVersion, previousKeys)`。
- **要写的测试**：VC-U01（`of` 的表驱动：11 位、前后空白、第二位 2、10 位、12 位、`+86` 形式、空串）；ENC-U01（往返、列格式三段、初始向量每次不同）、ENC-U02（篡改密文与初始向量抛 `FieldCryptoException`、格式不对抛异常）、ENC-U03（按 `previousKeys` 的版本选密钥、版本不在配置里抛 `IllegalStateException`）、ENC-U04（盲索引同一值恒同、不同值不同、和密钥绑定）、ENC-U05（`masked()` 与 `toString()` 都是 `138****5678`）、ENC-U06（密钥不是 Base64、31 字节抛异常，合法值成功）、ENC-U07（`MaskingMessageConverter` 的表驱动：11 位、E.164、消息中间、12 位与 10 位不替换）、ENC-U08（`ApplicationContextRunner`：有密钥起得来、空密钥起不来——造法见用例 ENC-U08，不起完整上下文）；BND-D01（同盲索引第二行违反 `ux_users_phone_blind_index`、同 `wechat_openid` 第二行违反 `ux_users_wechat_openid`、多行 NULL 互不冲突）。
- **怎么验证**：`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 认 `users` 的新列，张数不变（F-005 合并后的十八）；`ArchitectureRules` 四条规则通过——`shared.infrastructure` 被现有通配覆盖）；`git diff services/api/openapi.json` 为空（本任务不加接口）。
- **步骤**：
  - [ ] 写 `PhoneNumberTest`、`AesGcmFieldCipherTest`、`MaskingMessageConverterTest`、`UsersPhoneWechatConstraintsTest`，跑，确认失败
  - [ ] 写 V0021；写 `FieldCipher`、`AesGcmFieldCipher`、`FieldEncryptionProperties`、`FieldEncryptionConfig`；写 `PhoneNumber`；写转换器和 `PhoneColumnConverters`（先试 `BeanContainer`，结论写进执行记录）
  - [ ] 改三个配置文件、`IntegrationTest` 注解、logback、compose 的两行；更新写死清单的 CSV
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加手机号的字段加密、值对象和用户表的新列`

### Task 2：验证码：聚合与表（V0022）、短信网关的两个实现、测试取码接口、清理任务

- **改哪些文件**：
  - 新建 `account/domain/VerificationCode.java`（`@Entity`，表 `verification_codes`；工厂 `issue(id, userId, purpose, phoneBlindIndex, salt, codeHash, now)`，常量 `VALIDITY`、`SEND_INTERVAL`、`MAX_PER_PHONE_PER_DAY`、`MAX_PER_USER_PER_DAY`、`MAX_ATTEMPTS`；方法 `matches(byte[])`、`recordFailedAttempt(now)`、`isUsableAt(now)`）、`VerificationCodePurpose.java`（`BIND_PHONE`、`RESET_PASSWORD`）、`VerificationCodeRepository.java`（设计 1.2.3 节的八个方法）、`exception/SmsDeliveryException.java`（不挂错误码）
  - 新建 `account/domain/SmsGateway.java`（接口，javadoc 写明调用方放事务外）
  - 新建 `account/application/AccountSecurityService.java`（本任务只有 `purgeExpiredVerificationCodes` 一个 purge 方法，`@Transactional`；微信的那个 Task 4 加）、`SentSmsCodes.java`（`Optional<String> latest(String e164)`，测试取码的应用层端口）
  - 新建 `account/infrastructure/persistence/JpaVerificationCodes.java`（`@Modifying` 的计数与更新语句，照 `JpaSessions` 的写法）、`VerificationCodeRepositoryImpl.java`
  - 新建 `account/infrastructure/client/`（新包）：`SmsProperties.java`（`endpoint`、`accessKeyId`、`accessKeySecret`、`signName`、`templateCode`）、`AliyunSmsGateway.java`（SDK 调用收进一个包私有的窄接口，造法见用例 VC-U06；`Code="OK"` 算成功，其余和超时翻成 `SmsDeliveryException`）、`FixedSmsGateway.java`（最近发的码按 E.164 存进程内 `ConcurrentHashMap`，上限 1000 个号码淘汰最早，同号覆盖；同时实现 `SentSmsCodes`；带只给测试用的开关 `failNextSend()`——下一次 `send` 抛 `SmsDeliveryException`，设计 1.4 节）
  - 新建 `config/SmsConfig.java`（按 `app.sms.provider` 条件装配；`fixed` 时 `FixedSmsGateway` 同时作 `SentSmsCodes` 的 bean）
  - 新建 `account/api/TestSmsController.java`（`@ConditionalOnProperty(name = "app.sms.provider", havingValue = "fixed")` 挂在类上；`PATH` 常量 `/api/v1/test/sms/latest-code`；查询参数 E.164 或 11 位，服务端规范化）
  - 新建 `src/main/resources/db/migration/V0022__create_verification_codes.sql`（DDL 照设计 3.2 节：两条 `CHECK`、三条索引、外键）
  - 修改 `account/application/RetentionProperties.java`（加 `verificationCodeDays`，`@Min(1)`）、`AccountMaintenanceJobs.java`（加 `purgeExpiredVerificationCodes`，`@Scheduled(cron = "0 31 4 * * *", zone = "Asia/Shanghai")`，删除行数记 INFO）、`src/main/resources/application.yml`（`app.retention.verification-code-days: 1`；`app.sms.provider: fixed`、`app.sms.endpoint` 缺省、两个 access-key 的占位符）
  - 修改写死清单：`schema/SchemaMatchesDesignMigrationTest.java`（张数加一——F-005 合并后的十八张改十九张、`EXPECTED_FOREIGN_KEYS` 加 `fk_verification_codes_user_id`、类注释的张数）、两个 CSV（`verification_codes` 的 11 列、`verification_codes_pkey` 和 3 条 `ix_`）；`shared/api/OpenApiContractTest.java`（加测试取码一条——现值加 1、`@DisplayName` 的数量、`noneMatch` 改成精确豁免 `TestSmsController.PATH`）；重新导出 `services/api/openapi.json`
  - 修改 `deploy/compose.yaml`（`APP_SMS_PROVIDER` 缺省 `fixed`、`ALIYUN_SMS_ACCESS_KEY_ID/SECRET`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE` 五行透传）
  - 测试：新建 `account/domain/VerificationCodeTest.java`（VC-U02..U04）、`account/infrastructure/client/AliyunSmsGatewayTest.java`（VC-U06，对着窄接口的假实现）、`account/infrastructure/client/FixedSmsGatewayTest.java`（VC-U07）、`account/api/TestSmsControllerTest.java`（VC-U08，`ApplicationContextRunner`）；新建 `account/infrastructure/persistence/VerificationCodeRepositoryIntegrationTest.java`（VC-D01、VC-D02）；VC-D03 放 `account/MaintenanceIntegrationTest.java`（现有的清理用例在那里，执行时核它的结构）
- **用到的接口**：`InProcessRateLimiter` 的上限思路（`FixedSmsGateway` 的 1000 个号码照它）、`@Modifying` 批量语句的先例、`AccountMaintenanceJobs` 现有两个任务的分工（job 只编排、事务在应用服务的 purge 方法上）、`BusinessDates.today`（配额的自然日）。
- **产出的接口**：`VerificationCodeRepository` 的八个方法（设计 1.2.3 节的表）；`SmsGateway.send(PhoneNumber to, String code)`；`SentSmsCodes.latest(String e164)`；`AccountSecurityService.purgeExpiredVerificationCodes(Instant now)`；`TestSmsController.PATH`。
- **要写的测试**：VC-U02（有效期边界：`T0+4分59秒`、恰好 5 分钟、`+5分1秒`）、VC-U03（错 5 次作废、第 6 次调用不再变）、VC-U04（枚举两个取值、五个常量的数值钉在聚合上）、VC-U06（参数映射、`OK` 判定、异常翻译——造法见用例 VC-U06）、VC-U07（同号覆盖、满 1000 淘汰最早、没发过返回 empty）、VC-U08（`fixed` 时控制器 bean 在、`aliyun` 时不注册）；VC-D01（两条 `CHECK` 逐条违反、三条索引在、表里没有明文列）、VC-D02（`findLatestUsable` 取最近一条可用、`consumeIfUsable` 两次一 0、计数、`deleteById`、`deleteExpiredBefore`）、VC-D03（阈值 = now − 保留天数，过期超保留期的删、期内和未过期的留）。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.account.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（十九张表；契约清单现值加 1；`ArchitectureRules` 通过——`account.infrastructure.client` 落在现有通配里）；`pnpm gen:api:check` 此时不用跑（前端 Task 8 才用新类型）。
- **步骤**：
  - [ ] 写 `VerificationCodeTest`、迁移与仓储的用例、两个网关的单元测试、`TestSmsControllerTest`，跑，确认失败
  - [ ] 写 V0022；写聚合、枚举、仓储接口与实现；写 `SmsGateway` 两个实现、`SmsProperties`、`SmsConfig`、`TestSmsController`
  - [ ] 加 `AccountSecurityService` 的 `purgeExpiredVerificationCodes`、`AccountMaintenanceJobs` 的新任务、`RetentionProperties` 与 application.yml、compose 的五行
  - [ ] 重新导出 `openapi.json`，更新契约清单（现值加 1）和张数（十九）
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加验证码的聚合、短信网关和取码的测试接口`

### Task 3：审计的五个动作（V0023）；手机号的绑定与解绑

- **改哪些文件**：
  - 修改 `account/domain/AuditAction.java`（加 `PHONE_BOUND`、`PHONE_UNBOUND`、`WECHAT_BOUND`、`WECHAT_UNBOUND`、`PASSWORD_RESET_BY_SMS`）、`account/application/AuditLogService.java`（加五个记录方法，签名照设计 5.5 节：手机号的参数是掩码字符串，带结果的带 `AuditResult`）
  - 新建 `src/main/resources/db/migration/V0023__widen_audit_actions_for_account_security.sql`（删旧约束、按现有的 11 个取值加本 feature 的 5 个重建 `ck_audit_logs_action`，照 `V0015` 的写法；**基数在动手前对着 `AuditAction` 的实际取值核一遍**）
  - 修改 `account/AuditActionsMigrationTest.java`（`LEGAL_ACTIONS` 加 5 个变 16、总数断言 11 改 16、用例名和 `@DisplayName` 里的数量说法一起改）
  - 修改 `account/domain/User.java`（五个字段：`phone` 挂 `PhoneNumberCipherConverter` 的 `@Convert`、`phoneBlindIndex`、`phoneBoundAt`、`wechatOpenid`、`wechatBoundAt`；四个方法 `bindPhone(phone, blindIndex, now)`、`unbindPhone(now)`、`bindWechat(openid, now)`、`unbindWechat(now)`——绑微信与绑手机号互相独立，`bindWechat` 不查手机号、没有前置条件）、新建 `account/domain/UserTest.java` 或在现有聚合测试里补（BND-U01..U03）
  - 新建 `account/domain/exception/` 下七个类：`VerificationCodeInvalidException`、`VerificationCodeRevokedException`、`PhoneAlreadyBoundException`、`PhoneNotBoundException`、`PhoneTakenException`、`SmsTooFrequentException`、`SmsDailyLimitReachedException`
  - 修改 `account/domain/UserRepository.java` 与 `infrastructure/persistence/JpaUsers.java`、`UserRepositoryImpl.java`（加 `findByPhoneBlindIndex(String)`、`findByWechatOpenid(String)`，方法名派生）
  - 修改 `account/application/dto/UserResponse.java`（`phone`、`phoneBoundAt` 可空，`wechatBound` 布尔；全部 `requiredMode = REQUIRED`、可空加 `nullable`）
  - 新建 `account/application/dto/SendPhoneCodeRequest.java`（`@NotBlank` + `@Pattern(regexp = "1[3-9]\\d{9}")`，compact 构造器里 `phone == null ? null : phone.trim()`）、`BindPhoneRequest.java`（两个字段都加 `@Pattern`，设计 2.2 节）、`UnbindByPasswordRequest.java`（`currentPassword`，解绑手机号和微信共用）
  - 修改 `account/application/AccountSecurityService.java`（发码、绑定、解绑的编排：已绑定先拦不消费验证码（聚合拦，设计 1.7 节；断言见用例 BND-I05）→ 按盲索引查重 → 配额核对 → 生成 6 位码、算散列 → 落库事务提交后发送、失败删行（VC-U05）；解绑先 `user.matches`、错则先记审计失败再抛（照 `PasswordService.change` 的写法）；编排本身无事务）、`UserService.java`（加 `applyPhoneBinding`，`@Transactional`：`consumeIfUsable` + `bindPhone` + 保存 + 审计，撞 `phone_blind_index` 唯一约束时翻译成 `PhoneTakenException`；`listByIds` 的映射改成不填 `phone` 的那个——它是 `family` 的两个服务取用户名和昵称的“看别人”上下文（FamilyService.java:203-204、MemberProfileService.java:95-104），javadoc 跟着写明；`get`、注册登录、改密码、绑定解绑用的“本人”映射照旧填完整号码）
  - 新建 `account/api/AccountSecurityController.java`（三个端点 `POST /users/me/phone/code`、`POST /users/me/phone`、`POST /users/me/phone/unbind`，路径常量照 `UserController.PATH_ME` 的写法挂常量）
  - 新建 `account/infrastructure/ratelimit/AccountActionRateLimitFilter.java`（五条路径的字符串常量一次写全——两条微信路径 Task 4 才有端点，常量不依赖它；键传 `SecurityContextHolder` 里 `CurrentUser.userId` 的字符串，没登录直接放行）、修改 `RateLimitProperties.java`（加 `accountActionPerMinute`）、`application.yml`（`account-action-per-minute: 10`）、`config/AccountConfig.java`（限流器与过滤器的 bean）、`config/SecurityConfig.java`（过滤器插在 `SessionAuthenticationFilter` 之后）
  - 重新导出 `openapi.json`、修改 `OpenApiContractTest.java`（现值加 4）
  - 测试侧：新建造"已绑定手机号的用户"的辅助（发码 → 经 `GET /api/v1/test/sms/latest-code` 取码 → 绑定，三步都走接口；放 `support/`，名字执行时定，后面任务的乙都用它）；新建 `account/AccountSecurityEndpointsIntegrationTest.java`（BND-I 系列）、`account/AccountSecurityPhoneConcurrencyIntegrationTest.java`（BND-C01、BND-C03，照 `RegistrationIntegrationTest` 的并发写法）、`account/AccountSecurityServiceTest.java`（BND-U04、VC-U05）、`account/AccountSecurityValidationTest.java`（切片的参数校验，BND-I04，照 `AccountControllerValidationTest` 的写法）；`UserService` 的单元用例（放进现有的 `UserServiceTest`，没有就新建）——BND-U08（`applyPhoneBinding`、`applyWechatBinding` 一类落库方法里用户仓储替身保存时抛 `DataIntegrityViolationException` → `PhoneTakenException`、`WechatTakenException`；翻译写在落库方法里，照 `AuthService.register` 捕获后抛 `UsernameTakenException` 的先例）；ENC-U09（绑定了手机号的用户经 `listByIds` 读出来 `phone` 为 null、经 `get` 读出来是完整号码；放进现有的 `UserServiceTest`，没有就新建）
- **用到的接口**：`User.matches(rawPassword, gateway)`、`PasswordService.change` 的"先验后抛、审计失败在事务外"编排、`UserService` 的 `@Transactional` 落库方法模式、`UserRepositoryImpl` 的 `TransactionTemplate`、`FieldCipher.blindIndex`、`MessageDigest.isEqual` 的恒定时间比较（照 `AuthService` 邀请码的比较）、`DataIntegrityViolationException` 翻译的先例（含注释口径）、`RateLimitFilter` 的 429 写出与 `RequestPaths.routingPath`。
- **产出的接口**：`AccountSecurityService` 的发码、绑定、解绑手机号编排（形状照设计 1.5、1.6 节，参数含 `ClientInfo client` 与 `Instant now`）；`UserService.applyPhoneBinding(...)`；`AccountActionRateLimitFilter`（五条 `/users/me/**` 写路径共用一个每用户每分钟限流器）。
- **要写的测试**：BND-U01（已绑定再绑抛 `PhoneAlreadyBoundException`、字段与绑定时刻写入）、BND-U02（没绑定解绑抛异常；解绑清四个字段不动会话）、BND-U03（绑微信与绑手机号互相独立、没有前置条件、重复绑与未绑解绑的异常）；BND-I01（乙的 `/users/me` 三字段、甲的为 null）、BND-I04（切片：`phone` 的 `NOT_BLANK`/`INVALID_FORMAT`、trim 后过校验）、BND-I05（已绑定两次都 `ACC_PHONE_ALREADY_BOUND`、验证码行未被消费——聚合先拦，设计 1.7 节）、BND-I06（`ACC_PHONE_TAKEN`，响应正文无明文）、BND-I07（绑定 200 带完整号码、审计 `PHONE_BOUND`/`SUCCESS`/掩码）、BND-I08（错密码 422 + 审计失败、正确密码解绑、可重绑）、BND-I09（没绑定解绑 `ACC_PHONE_NOT_BOUND`、无审计新行）、BND-I10（两个会话照旧）、BND-I11（错 5 次作废、第 6 次正确码 `ACC_VERIFICATION_CODE_REVOKED`）；BND-C01（并发绑同一号码恰好一 422 一 200）、BND-C03（同一码并发恰好一成功）；VC-U05（发送失败删验证码行、重试不被 60 秒卡住）；VC-I01（发码 200、取码 6 位数字、11 位查询串规范化、重发的码不同）、VC-I02（59 秒 422、恰好 60 秒整 200——左闭右开，用例 VC-I02）、VC-I03（每号每天 10 条边界、自然日翻篇）、VC-I04（每用户每天 10 条换号码也算）、VC-I05（每用户每分钟 10 次 429 带 `Retry-After`、乙不受影响）、VC-I06（日志无明文、有掩码、验证码不进日志——`TestLogs`）；VC-I07（接口层的 `ACC_SMS_SEND_FAILED`：集成测试 `@Autowired` 的 `FixedSmsGateway` 打开 `failNextSend()` → 发码 422、`verification_codes` 里甲的行没增加；再发一次 200）；BND-U08（`UserService` 的落库方法：用户仓储替身保存时抛 `DataIntegrityViolationException` → `PhoneTakenException`、`WechatTakenException`）；ENC-U09（`listByIds` 不填 `phone`、`get` 填完整号码）；ENC-D01（绑定后密文列无明文、盲索引与现算相等、`phone_bound_at` 有值）、ENC-D02（直接换列后按值对象读回、按新盲索引查得到旧盲索引查不到）；ENC-I01（成员条目 `phone` 为 null、`ACC_PHONE_TAKEN` 的正文与日志无明文）。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.account.*' --tests '*family*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（契约清单现值加 4；`AuditActionsMigrationTest` 认 16 个动作；`ArchitectureRules` 通过——过滤器读 `CurrentUser` 的方向照 `PasswordChangeRequiredFilter` 的既有做法）。
- **步骤**：
  - [ ] 核 `AuditAction` 的实际取值；写 `AuditActionsMigrationTest` 的新清单和聚合、编排的测试，跑，确认失败
  - [ ] 写 V0023 和审计的五个方法；改 `User` 聚合、两个查询、`UserResponse`
  - [ ] 写发码、绑定、解绑的编排、控制器、DTO；写 `AccountActionRateLimitFilter` 和装配
  - [ ] 写集成与并发的用例、造乙的夹具；重新导出 `openapi.json`，更新契约清单（现值加 4）
  - [ ] 跑全量命令，确认通过
  - [ ] 提交：`feat(api): 加手机号的绑定与解绑接口和审计的五个动作`

### Task 4：微信的绑定与解绑：授权状态（V0024）、网关与回调

- **改哪些文件**：
  - 新建 `src/main/resources/db/migration/V0024__create_wechat_auth_states.sql`（DDL 照设计 3.2 节：`ux_wechat_auth_states_state_hash`、外键、`ix_wechat_auth_states_expires_at`、**`ix_wechat_auth_states_user_id`**（外键列的索引，数据库规范 6.1））
  - 新建 `account/domain/WechatAuthState.java`（`state` 不落库、只存 SHA-256；`isUsableAt`、`consume`；10 分钟过期）、`WechatAuthStateRepository.java`（`save`、`findByStateHash`、`consumeIfUsable`、`deleteExpiredBefore`）、`WechatGateway.java`（`authorizationUrl(String state)`、`Optional<String> exchangeOpenid(String code)`）、`exception/WechatAlreadyBoundException.java`、`WechatNotBoundException.java`、`WechatTakenException.java`
  - 新建 `account/infrastructure/persistence/JpaWechatAuthStates.java`、`WechatAuthStateRepositoryImpl.java`
  - 新建 `account/infrastructure/client/WechatProperties.java`（`appId`、`appSecret`、`publicBaseUrl`）、`WechatOpenPlatformGateway.java`（`RestClient`；URL 拼接照事实的参数形状；`errcode` 非 0 或超时返回 empty 记 WARN）、`FixedWechatGateway.java`（授权地址回到本站回调、`code = "test-" + state`、openid 按 code 派生 SHA-256 前 16 位）
  - 新建 `config/WechatConfig.java`（按 `app.wechat.provider` 装配；`RestClient.Builder` 连接 3 秒读取 5 秒）、修改 `src/main/resources/application.yml`（`app.wechat.provider: fixed`、两个 app-id/secret 占位符、`app.wechat.public-base-url` 缺省 `http://localhost:3000`）
  - 修改 `account/application/AccountSecurityService.java`（发起授权：已绑先拦、生成 state 落库、返回 `authorizationUrl`；回调：`findByStateHash` + `isUsableAt` → `consumeIfUsable` 原子消费 → 事务外 `exchangeOpenid` → 按 state 行的用户核 `findByWechatOpenid` → 落库事务里 `bindWechat` + 审计；任何失败重定向 `wechat=failed`，查重命中或撞约束 `wechat=taken`；回跳缺 `code` 或 `state` 也走 `wechat=failed` 的重定向——两个查询参数按可缺声明 `required = false`，不落成 400 或 422 的 JSON；解绑微信照解绑手机号的次序）、`AccountSecurityController.java`（加 `POST /users/me/wechat/authorizations`、`POST /users/me/wechat/unbind`、`GET /api/v1/auth/wechat/callback`——回调是方法级全路径，302 到 `<public-base-url>/settings/account?wechat=bound|taken|failed`）
  - 修改 `config/SecurityConfig.java`（`permitAll` 加 `/api/v1/auth/wechat/callback`）、`AccountSecurityService.java`（加 `purgeExpiredWechatAuthStates`）、`AccountMaintenanceJobs.java`（04:31 的任务加第二次调用：两个仓储的 `deleteExpiredBefore` 各删各的，一次任务两次调用）
  - 修改写死清单：`SchemaMatchesDesignMigrationTest.java`（十九张改二十张、`fk_wechat_auth_states_user_id`、类注释）、两个 CSV（7 列、4 条索引）；重新导出 `openapi.json`、`OpenApiContractTest.java`（现值加 7）
  - 修改 `deploy/compose.yaml`（`APP_WECHAT_PROVIDER`、`APP_WECHAT_PUBLIC_BASE_URL`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET` 四行透传）
  - 测试：新建 `account/domain/WechatAuthStateTest.java`（BND-U07）、`account/infrastructure/client/WechatOpenPlatformGatewayTest.java`（BND-U05，`MockRestServiceServer`）、`account/infrastructure/client/FixedWechatGatewayTest.java`（BND-U06）、`account/WechatBindingEndpointsIntegrationTest.java`（BND-I12..I18、BND-C02；BND-D02 放 `WechatAuthStatesMigrationTest` 或仓储的集成测试文件，执行时定名）
- **用到的接口**：`SessionToken.generate` 的随机数与 base64url 写法、`SessionToken` 的 SHA-256 散列先例、`consumeIfUsable` 的单语句原子消费（Task 2）、`F-005` 用 `RestClient` 调汇率的路（`MockRestServiceServer` 测出网）、`SameOriginRequestFilter` 只查改状态方法（回调 GET 不受检）。
- **产出的接口**：`WechatGateway.authorizationUrl/exchangeOpenid`；`WechatAuthStateRepository` 的四个方法；回调的 302 重定向（三个取值）；`AccountSecurityService.purgeExpiredWechatAuthStates(Instant now)`。
- **要写的测试**：BND-U05（授权 URL 的参数形状、`openid` 提取、40029/40163/超时返回 empty 记 WARN）、BND-U06（替身的地址与派生规则：同 code 同 openid、不同 state 不同 code）、BND-U07（10 分钟边界、消费后不可用、聚合只有散列）；BND-D02（同 `state_hash` 第二行违反唯一约束、`consumeIfUsable` 两次、清理、外键索引在）；BND-I02（六条路径 401）、BND-I03（五条 POST 403 `ACC_PASSWORD_CHANGE_REQUIRED`、`/users/me` 放行、取码接口 403）、BND-I12（发起授权 200 带地址、已绑 422 `ACC_WECHAT_ALREADY_BOUND`）、BND-I13（回调 302 `wechat=bound`、`wechatBound` 变 true、昵称头像不变、审计 `WECHAT_BOUND`、state 行已消费）、BND-I14（伪造 state、过期、重放、code 无效四个分支都 `wechat=failed`、数据不变）、BND-I15（乙的 state 配甲的 code → `wechat=taken`）、BND-I16（解绑微信：错密码 422 + 审计失败、正确密码成功、会话照旧、可重绑）、BND-I17（五条 POST 跨站 403、回调 GET 不受检）、BND-I18（五条路径混着调满 10 次、第 11 次 429、乙不受影响）；BND-C02（并发回调恰好一 bound 一 taken，设计 1.6、2.2 节）；BND-I19（回跳缺 `code`——分不带 `state`、只带 `state` 两种——302 `wechat=failed`，不是 400 或 422 的 JSON，数据不变）；BND-I20（临时密码用户带会话调回调 → 403 `ACC_PASSWORD_CHANGE_REQUIRED`，数据不变）；BND-I14 的回调一律不带会话 Cookie 发（钉住公开放行）。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.account.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（二十张表；契约清单现值加 7；`SchemaMatchesDesignMigrationTest` 的外键索引检查过）。
- **步骤**：
  - [ ] 写聚合、网关、迁移与数据层的测试，跑，确认失败
  - [ ] 写 V0024；写 `WechatAuthState`、仓储、两个网关、`WechatProperties`、`WechatConfig`
  - [ ] 写发起授权、回调、解绑微信的编排和端点；`permitAll` 加回调；清理任务补第二次调用
  - [ ] 更新写死清单（二十张、CSV）；重新导出 `openapi.json`，更新契约清单（现值加 7）；compose 四行
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加微信的绑定与解绑和授权回调`

### Task 5：找回密码的两个公开接口：按地址限流、防枚举的次序

- **改哪些文件**：
  - 修改 `account/application/PasswordResetService.java`（加两个公开方法：发码——规范化用户名、查用户、不存在/格式不合法/没绑定统一 `phoneMasked = null` 不发不发码不记审计；已绑定核配额 → 生成 6 位码、算盲索引与盐散列 → 落库 → 提交后发送、失败删行；提交重置——口令规则在查用户之前 → 查用户（不存在照常走验证码校验）→ `findLatestUsable` + `matches`，错则 `recordFailedAttempt`、第 5 次后 `ACC_VERIFICATION_CODE_REVOKED` → 事务外 Argon2 散列 → `UserService.applySmsPasswordReset`）
  - 修改 `account/application/UserService.java`（加 `applySmsPasswordReset(userId, newPasswordHash, verificationCodeId, client, now)`：单个事务里 `consumeIfUsable`（0 行抛异常整体回滚）+ `user.changePassword`（清 `mustChangePassword`）+ `sessionService.revokeAll(userId, now)` + 审计 `PASSWORD_RESET_BY_SMS` 成功；加 `deleteVerificationCode(UUID id)`，`@Transactional`）
  - 新建 `account/api/PasswordResetController.java`（`POST /api/v1/auth/password-reset/code`、`POST /api/v1/auth/password-reset`，路径常量挂控制器；成功响应照 `EmptyResponse`）、新建 `account/application/dto/PasswordResetCodeRequest.java`（`username`）、`PasswordResetCodeResponse.java`（`phoneMasked` 可空）、`PasswordResetSubmitRequest.java`（`username`、`code` 的 `@NotBlank` + 6 位 `@Pattern`、`newPassword` 的 `@NotBlank` + `@Size(max = 200)` 宽松上限）
  - 修改 `config/SecurityConfig.java`（`permitAll` 加两条找回路径）、`RateLimitProperties.java`（加 `passwordResetCodePerMinute`、`passwordResetSubmitPerMinute`）、`RateLimitFilter.java`（`limiterFor` 加两个路径分支，各一个限流器）、`application.yml`（两个键默认 10）、`config/AccountConfig.java`（两个地址限流器的 bean）
  - 重新导出 `openapi.json`、修改 `OpenApiContractTest.java`（现值加 9，`@DisplayName` 的数量最后核一遍）
  - 测试：新建 `account/PasswordResetEndpointsIntegrationTest.java`（RST-I 系列）、`account/PasswordResetServiceTest.java`（RST-U01、RST-U02）；RST-D01 放 `VerificationCodeRepositoryIntegrationTest` 或绑定侧的集成文件（第三步要调绑定的校验路径，执行时定名）
- **用到的接口**：`PasswordPolicyDomainService.validate(rawPassword, username)`、`PasswordHashGateway.hash`、`SessionService.revokeAll(userId, now)`、`User.changePassword(newHash, now)`（本来就置 `passwordChangeRequired = false`）、`VerificationCodeRepository` 的查询与消费（Task 2）、`AuditLogService.recordPasswordResetBySms`（Task 3）、`DataIntegrityViolationException` 翻译先例。
- **产出的接口**：`POST /auth/password-reset/code`（200 `{phoneMasked}`，`null` 是正常分支）与 `POST /auth/password-reset`（200 `{}`）；两个地址限流器（每客户端地址每分钟 10 次，429 + `Retry-After`）。
- **要写的测试**：RST-U01（发码三分支同一形状、网关与仓储没被调、已绑定的调用次序）、RST-U02（提交的次序：口令规则 → 查用户 → 验证码 → 事务外散列 → 事务里消费 + 改密码 + 撤会话 + 审计；弱口令在查用户之前抛）；RST-D01（按用途隔离：`findLatestUsable` 各取各的、找回的码不能用于绑定）；RST-I01（已绑定显示掩码、没绑定 null）、RST-I02（不存在/格式不合法/没绑定三个响应完全同形、无验证码行）、RST-I03（只发到绑定的号码、没绑的号码取不到码）、RST-I04（参数校验表驱动：三条 `NOT_BLANK`、`code` 格式、`newPassword` 超宽松上限）、RST-I05、RST-I06（两个接口的地址限流 429 + `Retry-After`）、RST-I07（防枚举两行：不存在 + 弱口令 `ACC_PASSWORD_WEAK`、不存在 + 合规口令 `ACC_VERIFICATION_CODE_INVALID`）、RST-I08（错 5 次作废、恰好 5 分钟过期、重放拦住、全程密码不变）、RST-I09（弱口令验证码不作废、改好再提交就过）、RST-I10（成功：无 `Set-Cookie`、两个旧会话 401、旧密码 422 新密码 200、`mustChangePassword` 清掉——临时密码的造法照 `OperatorCommandIntegrationTest`（用例 RST-I10）、审计成功）、RST-I11（验证码错记审计 `FAILURE`、target 是输入的用户名）、RST-I12（临时密码用户对两个公开接口 403、不带会话放行）、RST-I13（解绑后 `phoneMasked` null、无验证码行）、RST-I14（两个公开 POST 跨站 403）。
- **怎么验证**：`./gradlew test --tests 'io.github.cwowhappy.familyfinance.account.*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（契约清单现值加 9，设计 3.3 节的构成核对：9 条 = 2 + 3 + 1 + 1 + 1 + 1）；`git diff services/api/openapi.json` 里只有找回的两条与 `UserResponse` 的三个字段。
- **步骤**：
  - [ ] 写 RST-U、RST-D01 和集成的测试，跑，确认失败
  - [ ] 写 `PasswordResetService` 的两个方法、`UserService` 的两个落库方法、控制器与 DTO
  - [ ] 改 `SecurityConfig` 的公开路径、两个地址限流器、`RateLimitFilter` 的两条分支、application.yml
  - [ ] 重新导出 `openapi.json`，更新契约清单（现值加 9）
  - [ ] 跑同一个命令，确认通过
  - [ ] 提交：`feat(api): 加短信验证码找回密码的两个公开接口`

### Task 6：加固与服务端的顺手改：同源校验按 `Host`、镜像缺省的配置、昵称按码点

- **改哪些文件**：
  - 修改 `shared/api/SameOriginRequestFilter.java`（`isSameOrigin` 的主机与端口改按 `Host` 请求头：协议仍按还原后的 `request.getScheme()`；`Host` 缺失或解析不出按跨站；`Origin` 省略端口按其协议默认端口补、`Host` 省略端口按还原协议默认端口补；`Origin` 带路径等杂质的既有拒绝保留）；`shared/api/SameOriginRequestFilterTest.java`（现有断言期望不变；按 HRD-U01 的表驱动补七种情形 + `Sec-Fetch-Site` 不参与比较）
  - 修改 `account/domain/User.java`（`register` 加码点校验：非空时 `codePointCount > 20` 抛 `DomainException(GlobalErrorCode.VALIDATION_FAILED, …)`、明细 `nickname`/`SIZE`，照 `PasswordPolicyDomainService` 对口令长度的写法）、`account/application/dto/RegisterRequest.java`（`@Size(max = 20)` 放宽成 `@Size(max = 200)` 宽松上限，注释跟着改）
  - 修改 `services/api/Dockerfile`（运行段 `COPY` 之后 `ENTRYPOINT` 之前加 `ENV SPRING_PROFILES_ACTIVE=test`，带注释）
  - 修改 `.github/workflows/ci.yml`（"准备重置密码账号"一步的"不带 Origin"注释随决策 11 更新——同源校验按 `Host` 比较后这一步可以带 `Origin`，行为恢复浏览器语义）
  - 服务端的顺手改（设计第 6 章第二张表）：springdoc 的响应媒体类型统一声明 `application/json`（F-002 遗留 12 的服务端半；落点在 `config/OpenApiConfig.java` 或 application.yml，执行时核）；`shared/api/RestAuthenticationEntryPoint.java`（未登录的告警降为不带堆栈的 DEBUG，F-002 遗留 15 的服务端半）；流水列表的 `page` 加服务端上限（F-003 遗留 6，照 `pageSize` 上限 100 的先例，落点执行时核）；来源地址记录前按 `InetAddress` 规范化 IPv6 的压缩记法（F-004 遗留 16 的服务端半，落点执行时核）；九条新接口的错误响应声明核一遍（Task 3 到 5 起头，此处收口）+ 存量接口补高频几条（F-003 遗留 6 的另一半）
  - 测试：`SameOriginRequestFilterTest`（HRD-U01）；`RegistrationIntegrationTest` 补两行 + 现有 `tooLongNicknameFailsValidation` 的注释更新（HRD-I01；HRD-U02 放 `User` 聚合的单元测试）
- **要写的测试**：HRD-U01（七种情形的表驱动：8088 同源放行——钉住加固本身；Origin 无端口、异主机同端口、`Host` 缺失、`Host` 畸形、带路径的 Origin 都 403；现状场景放行；`Sec-Fetch-Site` 分支不变）；HRD-U02（20 个 emoji 保存成功、21 个码点抛明细 `nickname`/`SIZE`）；HRD-I01（注册两笔：emoji 成功、21 个码点 422——现有 21 个"二"样本期望不变）；既有集成用例回归（`SameOriginRequestFilterIntegrationTest`、`SecurityRulesIntegrationTest` 的两条行为不变——核过它们的 `Origin` 与 `Host` 同值）。
- **怎么验证**：`./gradlew spotlessApply check` 通过；镜像的验证（部署面行为，无自动化用例，MAN-42 核对）：本机构建镜像后不带环境变量 `docker run`，预期启动失败且错误指向 `FIELD_ENCRYPTION_KEY` 或 `REGISTRATION_INVITE_CODE` 缺失；编排起的环境照常健康（`docker compose --env-file deploy/.env.local -f deploy/compose.yaml up -d --wait`）。
- **步骤**：
  - [ ] 写 HRD-U01 的表驱动和昵称的用例，跑，确认失败
  - [ ] 改 `SameOriginRequestFilter`、`User.register`、`RegisterRequest`、`Dockerfile`
  - [ ] 做服务端的顺手改四件；核九条新接口的错误响应声明、补存量高频几条
  - [ ] 裸跑镜像验证 fail closed；编排放的环境照常健康
  - [ ] 跑全量命令，确认通过
  - [ ] 提交：`fix(api): 让同源校验按 Host 比较并给镜像缺省的配置`
  - [ ] 提交：`fix(api): 改昵称的长度校验为按码点并处理服务端遗留小项`

### Task 7：覆盖率的整体门槛；接口服务的收尾

- **改哪些文件**：修改 `services/api/build.gradle.kts`（`jacocoTestCoverageVerification` 加一条 `element = "BUNDLE"` 的规则：`LINE ≥ 0.90`、`BRANCH ≥ 0.80`；现有 `*.domain.*` 类级分支 0.90 的规则照旧——决策 13）；`shared/api/OpenApiContractTest.java`（九条新增、`@DisplayName` 的数量最后核一遍）；`services/api/openapi.json`（最后再导一次，`git diff` 核对只有 F-006 的东西）。无新的主代码改动。
- **要写的测试**：无新编号；F-001 到 F-006 的全部用例回归通过（有不通过的回到对应任务修）。
- **怎么验证**：`./gradlew cleanTest spotlessCheck check jacocoTestReport`（先导出 Docker 的两个环境变量；同一时间只跑一个 Gradle 进程；输出写进文件；看结果文件的时间戳确认真的执行了），全部通过；整体行 ≥ 90%、分支 ≥ 80% 生效，领域层有分支的类每个不低于 90%（含 `account.domain` 的新类）；搜一遍本次新测试里的 `Instant.now()`、`LocalDate.now()`、`System.currentTimeMillis()`。
- **步骤**：
  - [ ] 加覆盖率的整体规则；跑全量，确认两条底线都过
  - [ ] 核契约清单（九条新增、`@DisplayName`、可空字段）；搜违时的取时调用
  - [ ] 提交：`build(api): 加整体覆盖率的门槛并核契约清单`

## 5. 前端

### Task 8：账号安全页：手机号、微信两项和当前用户的新字段

- **改哪些文件**：
  - 跑 `pnpm gen:api`（Task 5 之后的 `openapi.json`；`types.gen.ts` 里出现 `phone`、`phoneBoundAt`、`wechatBound` 和七个新请求/响应类型）
  - 修改 `features/app-shell/components/UserMenu.tsx`（菜单项"设置"改名"账号安全"，地址不变；顶部导航的"设置"项保留）、`UserMenu.test.tsx`（补"账号安全"菜单项的断言）
  - 修改 `features/account-settings/api.ts`（加五个函数：发绑定验证码、绑定手机号、解绑手机号、发起微信授权、解绑微信，照现有封装的写法，名字执行时定）
  - 修改 `app/(app)/settings/account/page.tsx`（三段：手机号、微信、指向 `/change-password` 的链接卡片；`SessionList` 保留；服务端组件 `requireUser` 取 `/users/me` 把 `user` 交给三个客户端组件）
  - 新建 `features/account-settings/components/PhoneSection.tsx`（客户端：未绑定的三步表单——输入手机号、发出后 60 秒倒计时按钮暂时不能点、输入验证码提交；已绑定显示号码（去掉 `+86`，`13900000001`；别的国家码原样显示——设计 4.2 节）和解绑按钮）、`WechatSection.tsx`（客户端：点"绑定微信"调接口拿 `authorizationUrl` 后 `window.location.href` 跳转；已绑定只显示"已绑定"和解绑）、`UnbindPasswordModal.tsx`（`Modal` + `Form`，两个解绑共用；`ACC_WRONG_CURRENT_PASSWORD` 落密码框下）、`WechatCallbackNotice.tsx`（客户端：读 `?wechat=` 显示对应文案后 `router.replace` 清参数）；去掉 `+86` 的纯函数落 `features/account-settings/`（名字执行时定）
  - 删除 `features/account-settings/components/ChangePasswordSection.tsx`（及其测试；`ChangePasswordForm` 保留，改密码页还在用）
  - 错误落位照 `applyApiErrorToForm` 的口径：`VALIDATION_FAILED` 的 `phone` 明细落输入框下，业务错误码落表单上方的提示条
  - 修改共享夹具 `features/app-shell/test-fixtures.ts` 的 `aUser()`（十余个页面测试从这里导入）、`features/auth/components/LoginForm.test.tsx` 和 `lib/auth.test.ts` 的本地 `aUser()`（补 `phone: null`、`phoneBoundAt: null`、`wechatBound: false`）及生成后按类型报错逐个补的其它测试文件
  - 测试：新建/修改 `PhoneSection.test.tsx`、`WechatSection.test.tsx`、`UnbindPasswordModal.test.tsx`、`WechatCallbackNotice.test.tsx`、`app/(app)/settings/account/page.test.tsx`、`UserMenu.test.tsx`
- **用到的接口**：`GET /users/me`（`requireUser`，`lib/auth.ts`）、`POST /users/me/phone/code`、`POST /users/me/phone`、`POST /users/me/phone/unbind`、`POST /users/me/wechat/authorizations`、`POST /users/me/wechat/unbind`（Task 3、4）、`lib/use-form-submit.ts` 的 `useFormSubmit`、`router.refresh()`。
- **产出的接口**：无（组件只在本 feature 里用）。
- **要写的测试**：WEB-U68（菜单里有"账号安全"，指向不变）、WEB-U69（未绑定的页面：两项"未绑定"、只有绑定操作、改密码入口是指向 `/change-password` 的链接卡片、会话列表照旧）、WEB-U70（已绑定：显示 `13900000001` 不带 `+86` 和解绑、微信"已绑定"不显示标识）、WEB-U71（三步绑定：发码一次、倒计时、提交带 `phone` 与 `code`、成功后刷新）、WEB-U72（解绑对话框：错密码落框下、正确密码关闭并刷新）、WEB-U73（点绑定微信跳转——组件调 `window.location.assign`，测试替换它来断言；已绑定的显示）、WEB-U74（`?wechat=` 三个取值的文案、显示后清参数、无参数不显示）；WEB-U77 里账号安全页的三种（发码 `ACC_SMS_TOO_FREQUENT`、发码 `ACC_SMS_SEND_FAILED`、绑定提交 `ACC_PHONE_TAKEN`，都落提示条）。
- **怎么验证**：上面那串命令；在真实运行的应用里打开账号安全页：未绑定；替身下经取码接口拿码绑定手机号后看已绑定；替身下点“绑定微信”经 `FixedWechatGateway` 回跳，看 `?wechat=bound` 的提示和微信一项的“已绑定”；手工以 `?wechat=taken`、`?wechat=failed` 打开，核三种文案和显示后地址栏的参数被清掉；只启用人民币账本的首页。
- **步骤**：
  - [ ] 跑 `pnpm gen:api`，确认 `types.gen.ts` 里多了三个字段和新类型；补各测试文件的用户夹具
  - [ ] 写测试，跑，确认失败
  - [ ] 改 `UserMenu`、页面与四个新组件；删 `ChangePasswordSection`；加 `api.ts` 的五个函数
  - [ ] 跑同一个命令，确认通过；真实应用里两种状态各看一遍
  - [ ] 提交：`feat(web): 让账号安全页管手机号和微信的绑定`

### Task 9：忘记密码页的三步找回流程

- **改哪些文件**：修改 `features/auth/api.ts`（加发找回验证码、提交重置两个函数）；修改 `features/auth/components/ForgotPasswordForm.tsx`（三步用组件内的 `useState`：输入用户名提交 → `phoneMasked` 非空显示掩码与倒计时、可重发，下方验证码与新密码（含确认，照注册表单的两次输入写法）；`phoneMasked` 为空显示"这个账号没有绑定手机号，请联系产品负责人重置"——现有的提示文案删除；成功显示"密码已重置，请用新密码登录"和去登录的链接，不自动登录；`ACC_VERIFICATION_CODE_*` 提示后可重新获取、掩码不重填；`ACC_PASSWORD_WEAK` 时已填的验证码保留）；修改 `ForgotPasswordForm.test.tsx`（现有两条的处置照用例表 README：第一条改成掩码分支断言、第二条保留）；测试新增 WEB-U75、WEB-U76 和 WEB-U77 里忘记密码页的两种。
- **用到的接口**：`POST /auth/password-reset/code`、`POST /auth/password-reset`（Task 5）、`apiClient` 的错误转换（`ApiError` 的 `message` 直接展示）。
- **产出的接口**：无。
- **要写的测试**：WEB-U75（乙的用户名显示掩码与倒计时、甲的显示联系产品负责人、空用户名不调接口）、WEB-U76（提交正文、成功提示与去登录链接）、WEB-U77 里忘记密码页的两种（`ACC_PASSWORD_WEAK` 保留验证码可重交、`ACC_VERIFICATION_CODE_INVALID` 后"重新获取"可用）。
- **怎么验证**：上面那串命令；真实运行的应用里用没绑定的账号和绑定的账号各走一遍（替身下经取码接口拿码走到提交）。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 重写 `ForgotPasswordForm` 的三步；加 `api.ts` 的两个函数；按 README 处置现有两条用例
  - [ ] 跑同一个命令，确认通过；真实应用里两种账号各走一遍
  - [ ] 提交：`feat(web): 重写忘记密码页为三步找回的流程`

### Task 10：前面 feature 留下的前端打磨项

照设计第 6 章第二张表里前端的部分逐条处理；改掉的在 F-002、F-003、F-004 的遗留清单里标注"已处理"（标注随 Task 12 的文档同步一起提交也可以，执行时选一头）。新用例 WEB-U78（日期控件，决策 16）、WEB-U79（详情 404）；受影响的现有用例跑过。

- **改哪些文件**：
  - F-003 遗留 10（产品负责人 2026-12-29 确认，决策 16；设计 4.5 节）：`TransactionFilters` 的两个日期文本框换成 antd 的 `DatePicker`（值是 dayjs，提交时格式化回 `YYYY-MM-DD` 走现有 `toHref`；"全部日期"勾上时禁用、两个都清空又没勾"全部日期"时照 F-004 决策 17 视同全部日期、`DATE_PATTERN` 的两条表单校验随文本框删除）；`apps/web/package.json` 加 `"dayjs": "1.11.23"`，跑 `pnpm install`（锁文件跟着变，提交带上）；`TransactionFilters.test.tsx` 里"填日期""清空日期"的步骤改"选日期"的写法、断言改控件的显示（WEB-U21、F3-U03 那几条，编号不变；F-003 用例表 WEB-U21 的文本框说法跟着改）
  - F-004 遗留 4（产品负责人 2026-12-29 确认；设计 4.6 节）：详情页 `app/(app)/transactions/[transactionId]/page.tsx` 把"取这一笔"请求的失败接住——"不在当前账本"与"不存在"两种响应（接口的 status 不动）调 Next 的 `notFound()` 显示 404 页，其余错误照旧落错误边界（接口对这两种响应的 code/status 执行时对着接口的实际响应核）
  - F-002 遗留 11：站内的入口 `a` 包 `button` 换成共享的 `AppLinkButton`（`Button` 带 `href`、走客户端导航；九处，以 grep 为准）
  - F-002 遗留 12 的前端半：`vitest.config.ts` 改 `.mts`；`start` 脚本改用 standalone 产物
  - F-002 遗留 13：表单收到 409 时生成新幂等键允许直接重交（落 `lib/use-form-submit.ts` 或调用处，执行时核）
  - F-002 遗留 14、F-003 遗留 17、F-004 遗留 17：端到端贴 antd 内部结构的选择器整批换成读 `aria-controls`/可访问名的写法（四个 spec 文件）
  - F-003 遗留 7：收拢"等宏任务"的测试写法成共享辅助；两个近似重复的日期校验器合一
  - F-003 遗留 9：分类下拉图标与名称的间距；F-003 遗留 16：首页合计旁注"含已归档账户"（照流水页"已归档"的注明写法）
  - F-004 遗留 6：档案表单开着时禁用行上的归档、删除；F-004 遗留 7：时间统一在客户端水合后格式化（沿用 `formatDateTime` 的单一实现）；F-004 遗留 16 的 e2e 半：E2E-10 的正则核对（服务端规范化在 Task 6）
  - 测试：WEB-U78（日期控件的值与地址栏 `from`、`to` 的双向对应：带着进来控件显示那两天、选日期后地址变、清空后参数消失、`from=abc` 的照 `readSearch` 现有读法处理）、WEB-U79（"不在当前账本"与"不存在"两种响应显示 404 页——`notFound` 替身照 `redirect` 替身抛哨兵错误的先例），落 `TransactionFilters.test.tsx` 与 `app/(app)/transactions/[transactionId]/page.test.tsx`
- **怎么验证**：上面那串命令；`pnpm test:e2e` 全部通过（选择器改动的四个 spec 在本机整套环境跑一遍）；真实应用里把动过的页面（记账入口、首页合计、档案页、分类下拉、流水页的日期控件）各打开一遍，个人账本下打开别的账本的一笔流水详情看 404 页。
- **步骤**：
  - [ ] 逐条改（每条一个提交或按域合并，以"一次提交只做一件事"为准）；加 `dayjs` 依赖后跑 `pnpm install`、锁文件随实现提交
  - [ ] 跑单元、端到端和真实应用的核对
  - [ ] 提交：`fix(web): 处理前面 feature 留下的前端打磨项`

## 6. 端到端、文档与收尾

### Task 11：端到端一条；持续集成的替身键与注册限流

- **改哪些文件**：
  - 新建 `apps/web/e2e/account-security.spec.ts`（一个串行分组 `test.describe.serial`、一条用例 E2E-24；**不标 `@smoke`**；`beforeAll` 经接口注册 1 个账号（`registerThroughApi` 会注销注册时自动登录的会话，页面上的登录在用例里做），用 `e2e/support.ts` 的 `registerThroughApi` 等现成辅助；手机号用 `139` 开头拼随机尾数的假号；文件头写本文件的注册预算；步骤照用例表：绑定（取码走 `GET /api/v1/test/sms/latest-code`）→ 退出登录 → 先 `test.slow()`（缺省 30 秒的三倍）、再 `test.setTimeout(150_000)` 置这一条的总超时，然后显式等待 61 秒（带注释：同一个手机号 60 秒内只能发一次，整套环境没有可拨的时钟；`test.slow()` 本身不是等待）→ 忘记密码三步（不点"重发"）→ 新密码登录成功、旧密码停登录页）
  - 修改 `.github/workflows/ci.yml`：`.env.ci` 的 heredoc 加五行——`APP_SMS_PROVIDER=fixed`、`APP_WECHAT_PROVIDER=fixed`、`APP_WECHAT_PUBLIC_BASE_URL=http://localhost:8088`、`FIELD_ENCRYPTION_KEY=<CI 专用假值>`（性质同 `ci-only-invite-code`）、`FIELD_ENCRYPTION_KEY_VERSION=1`；注册限流从 F-005 合并后的 40 调到 45（执行时对着那一行的现值核）；注册预算的注释按 PR 12/21 不变、全量 16/最坏 39 改写，另记一句 61 秒的等待（设计 5.9 节）
  - 修改 `apps/web/playwright.config.ts`（"每分钟 5 次"的旧说法改 45）、`e2e/auth.spec.ts`、`accounts.spec.ts`、`categories-and-search.spec.ts`、`family.spec.ts`（和 F-005 的 multi-currency spec，若已存在）的文件头预算注释——上面这六处之外，`e2e/support.ts`、`e2e/global-setup.ts` 的文件头也写着限流值（Task 11 实改八处），漏一处下一轮改预算的人就对不上账
- **用到的接口**：`GET /api/v1/test/sms/latest-code`（Task 2）、`logoutThroughApi`（`e2e/support.ts`）。
- **产出的接口**：无。
- **要写的测试**：E2E-24。
- **怎么验证**：`pnpm test:e2e account-security` 在本机的整套环境里通过（起法照 F-002 的 Task 15；跑之前停掉自己起在 3000 上的前端服务）；`pnpm test:e2e` 全部通过（F-001 到 F-005 的用例不变）；用一次故意失败的运行数注册的次数（让这条用例必然失败、开着重试，只跑这个文件，看库里多出来的用户数或接口服务的日志）：数出来和 16/39 对不上，就在这一步把限流调够，并在执行记录里写明；在浏览器里核一遍绑定的几步。
- **步骤**：
  - [ ] 写 E2E-24，跑，确认失败
  - [ ] 对着实现修到通过（实现有问题回到对应的任务修，不在这条用例里绕）
  - [ ] 故意失败的运行数注册次数，核对 16/39 的推算
  - [ ] 改 `ci.yml` 的五行与注释、`playwright.config.ts` 和各 spec 文件头；跑全部端到端
  - [ ] 提交：`test(web): 加账号安全的端到端用例并调注册限流`

### Task 12：文档同步

照技术设计第 6 章的两张清单改，产品负责人确认清单之后才动；版本号按各文档现在的修订记录估（都写"估计"，动笔之前对着每份文档的修订记录再核一遍；F-005 已各升过一版，下面的都是它再升一级的数）。

- **改哪些文件**（第一张：已确认的文档）：
  - `docs/product/问题与澄清记录.md`：新增一条澄清（四个产品规则的结论、默认处理表、第 6 章两张清单的确认，编号新取；估计 v0.15）
  - `docs/technical/安全设计.md`：3.2 节改已实现的新说法；4.2 公开路径补三条；第 6 章改已实现（列、盲索引、约束、规范化是 E.164、转换器、版本的口）、微信标识明文补一句；第 7 章补转换规则与 `PhoneNumber.toString`；第 9 章密钥表补环境变量名与镜像缺省 `test` 一句；第 10 章补五个审计动作；第 11 章补阈值表；第 13 章补密钥轮换任务的一行（估计 v0.9）
  - `docs/technical/数据模型.md`：3.4 节补两张用户级表、指向安全设计第 6 章一句；第 4 章 `users` 行核对后不变；第 5 章登记 F-006（估计 v0.9）
  - `docs/technical/接口契约.md`：2.3、第 3 章补 F-006 的 9 个接口与 `GET /users/me` 的三个新字段、第 5 章登记（估计 v0.10）
  - `docs/technical/总体架构.md`：3.8 节共享内核的内容清单补一条（`shared/infrastructure`：字段加密的实现、日志的掩码规则，F-006 起）；第 5 章任务表加"清理过期的验证码和授权状态，每天 04:31（上海时间），来自 F-006"；第 7 章补微信开放平台一行、"短信服务"行的措辞与 T-19 对齐（估计 v0.8）
  - `standards/代码规范.md`：3.2 节第 4 条"`shared`……目前只有 `domain` 和 `api` 两部分，没有 `application` 和 `infrastructure`"改成四部分的说法（`application` 是 F-004 起的、`infrastructure` 是 F-006 起的；估计 v0.9）
  - `docs/technical/部署架构.md`：4.1 环境变量清单补 5.2 节的键（含 `.env.ci` 两个 provider 是 `fixed`、测试服务器显式真实值）；镜像缺省 `SPRING_PROFILES_ACTIVE=test` 一句；第 11 章三个环境的差异表加"短信/微信网关"一行（估计 v0.8）
  - `docs/technical/技术选型记录.md`：T-19、T-21 补核实注记（追加不改旧记录）、新增 T-29 字段加密与盲索引（估计 v0.7）
  - `standards/测试规范.md`：第 2 章第 3 条改写成两条底线（决策 13，已确认，估计 v0.3）
  - `docs/product/specs/01-账号家庭与账本.md`：两处更正提案随新加的澄清条目（目标半句、处理逻辑第 10 步，估计 v0.4）
  - `CLAUDE.md`：check 的覆盖率句、公开路径句、"手机号和微信的绑定、找回密码随 F-006"改已实现、进度句、`shared` "现在有三部分"改四部分并补 `shared/infrastructure`——只改内容、不升版本
  - `docs/technical/README.md`：一览表里六份升版技术文档和技术选型记录的版本号改成新的——只改内容
  - `deploy/README.md`：2.4 节补本机 `.env.local`/`.env.ci` 与测试服务器 `.env` 的键（只改内容）；`deploy/.env.example`：补 5.2 节的键名和注释（不含值，只改内容）
- **第二张（前面 feature 留下的）**：F-001 遗留第 4、10、14 条标注"已处理"；F-002 到 F-004 的十七项打磨项逐条标注（改掉的标"已处理"、不改的写明原因；F-003 遗留第 10 条与 F-004 遗留第 4 条产品负责人 2026-12-29 已确认，标注"已处理"并注 WEB-U78、WEB-U79）；`LoginIntegrationTest`/`UserEndpointsIntegrationTest` 相关的说明照用例表 README 第 3 章核对。
- `services/api/README.md`（设计第 6 章第一张表的行，只改内容）：环境变量表补 `FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`、`APP_SMS_PROVIDER`、`APP_WECHAT_PROVIDER`；`account/` 的说明补绑定和找回密码；模块表补 `shared/infrastructure` 一行，“所以它没有 `infrastructure`”那句改掉；公开路径补三条；功能范围表 01 的说明补齐
  - `apps/web/README.md`（只改内容）：`account-settings/` 的说明改“账号安全：手机号和微信的绑定、修改密码、会话列表”；e2e 清单补“账号安全”
- **怎么验证**：`export LANG=en_US.UTF-8` 后 `python3 scripts/check-docs.py` 四项核对通过。
- **步骤**：
  - [ ] 改问题与澄清记录和产品规格
  - [ ] 改六份技术文档、技术选型记录、测试规范、代码规范
  - [ ] 改 `CLAUDE.md`、两个代码库的 README、`docs/technical/README.md`、`deploy/` 的两份、前几个 feature 的标注
  - [ ] 跑 `check-docs.py`
  - [ ] 提交：`docs: 同步账号安全涉及的文档`

### Task 13：收尾：整条分支的评审、执行记录、测试与验收、里程碑关闭、PR

- **做什么**：整条分支的评审按范围拆开（接口服务的领域与并发、接口服务的接口与安全、前端、文档），每一路的发现先对着代码核实再改；执行记录写全（每个任务的结果、转换器 `BeanContainer` 的试通与否、故意失败运行数出来的注册数、与计划不一致的调整）；[测试与验收]（进开发后落 `features/F-006-account-security/testing/README.md`）写覆盖率、端到端的结果、遗留问题表：**M1 完成标志的逐条回归**引用现有用例核对不重写（F-01/E2E-01、F-02/E2E-06 一级、F-03、F-04/E2E-21、E2E-22、F-16 与个人账本隐私/F-004 的 PER-I12、PER-I13、运维重置与临时密码/E2E-05），结果连同缺陷写进去；手工验收 MAN-40 到 MAN-44 的要点写进去（合并后由产品负责人在测试环境核对，依赖测试环境与 HTTPS 的条目在测试环境建好前登记为遗留、不阻塞里程碑关闭）；**遗留清零**：六个 feature 测试与验收里级别"严重"的为零，其余逐条过、不处理的登记原因和去向；`features/F-006-account-security/README.md` 的名片、`features/README.md` 的索引与状态；开 PR（正文照前五个 feature 的写法：做了什么、怎么验的、遗留什么），等四项检查（文档、前端、接口服务、端到端）通过。
- **里程碑关闭**（设计 5.11 节，本 feature 多的这一步；时序上都在合并之后）：F-006 的 PR 合并、`main` 上的全量运行通过、产品负责人验收通过之后，开一个文档 PR 把 `docs/product/里程碑.md` 的 M1 行改成已完成并填实际完成日（合并当日；照 F-003、F-004 合并后文档 PR 的先例），根 `README.md`、`features/README.md`、`CLAUDE.md` 的进度句一起改；文档 PR 合并后在 GitHub 上关闭 M1 里程碑（7 个 issue 随各自 feature 已关）。合并之前不把《里程碑》写成已完成。
- **怎么验证**：两个代码库的全部检查通过；`gh pr checks` 四项通过；合并之后盯 `main` 上的全量运行；里程碑的文档改动不进本 feature 的 PR，走合并后的文档 PR。
- **步骤**：
  - [ ] 四路评审，逐条核实、修改
  - [ ] 写执行记录、测试与验收（含 M1 完成标志的回归表）、更新 feature 的 README 与索引
  - [ ] 推送、开 PR、等四项检查
  - [ ] 控制者用 squash 合并；盯 `main` 上的全量运行；合并后等产品负责人验收，验收通过后开里程碑关闭的文档 PR、在 GitHub 上关闭 M1 里程碑

## 7. 用例到任务的对照

自动化的用例一共 97 条（七份用例 102 条里去掉 5 条手工验收）。每条落在能让它跑起来的那个任务里；数出来的对照见同目录的 `check-plan-coverage.py`。

| 任务 | 落在这里的用例 |
|---|---|
| 1 | VC-U01；ENC-U01 到 ENC-U08；BND-D01 |
| 2 | VC-U02、VC-U03、VC-U04、VC-U06、VC-U07、VC-U08；VC-D01 到 VC-D03 |
| 3 | BND-U01 到 BND-U04、BND-U08；BND-I01、BND-I04 到 BND-I11、BND-I21（合并后的更正，PR #34）；BND-C01、BND-C03；VC-U05；VC-I01 到 VC-I07；ENC-D01、ENC-D02；ENC-I01；ENC-U09 |
| 4 | BND-U05 到 BND-U07；BND-D02；BND-I02、BND-I03、BND-I12 到 BND-I20；BND-C02 |
| 5 | RST-U01、RST-U02；RST-D01；RST-I01 到 RST-I14 |
| 6 | HRD-U01、HRD-U02、HRD-I01 |
| 7 | 无新用例；全量回归 |
| 8 | WEB-U68 到 WEB-U74；WEB-U77 里账号安全页的三种 |
| 9 | WEB-U75、WEB-U76；WEB-U77 里忘记密码页的两种 |
| 10 | WEB-U78、WEB-U79（打磨项里两件已确认改动的用例）；其余打磨项随各 feature 原有用例回归 |
| 11 | E2E-24 |
| 12、13 | 不落自动化的用例；手工验收 MAN-40 到 MAN-44 的要点由 Task 13 写进测试与验收 |

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.1 | 2026-12-29 | 首次写成，评审通过（13 个任务）；过程和问题清单见[计划评审](评审.md) |
| v0.2 | 2026-12-30 | 执行期更正随文档同步（F-006 的 Task 12；提案清单 A 组、B 组产品负责人 2026-12-30 答复“全部按建议改”）：Task 3、Task 4 标题和正文里的迁移编号（总览表、第 1 节的基数、文件清单）改成对调后的（审计放宽实为 `V0023`、微信建表实为 `V0024`，与设计的 A10 同批）；Task 10 里“照 F-003 决策 17 视同全部日期”更正为 F-004 的决策 17（A9）；Task 11 的预算注释文件清单按实现更正（`e2e/support.ts`、`e2e/global-setup.ts` 的文件头也写着限流值，实改八处，B14）、`beforeAll` 的登录说法与 ③ 的超时口径按实现更正（B15）。Task 10 的链接按钮实为 13 个代码位置——计划正文里的“9 处”不改数字，以此为准（A22） |
| v0.3 | 2026-12-31 | 合并后的更正（PR #34）：第 7 节把 BND-I21 落在 Task 3 的行里，自动化 96 变 97；其余不动 |
