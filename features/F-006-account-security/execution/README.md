# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 9 个，共 13 个（2026-12-30 开工） |
| 提交的范围 | 分支 `feature/f-006-account-security`，从 `main` 的 `73b7076` 之后起（`811b872` 是这个 feature 的第一个提交：四份文档） |
| PR | 还没有 |

### 开工前的核对

动手之前通读计划，逐对核对共用文件或接口的任务：一个产出的和另一个用到的是否一致。核对的结果、发现的问题和怎么处理的，记在这里。没有共用的就写“无”。

执行的方式是 Superpowers 的子代理驱动（产品负责人在计划评审后答复“通过，开始开发”，和 F-001 到 F-005 相同）：每个任务由一个新的子代理实现，它提交之后由别的子代理对照任务说明和全局约束评审，通过了才进下一个；全部完成后对整条分支做一次整体评审。

这一遍核对着 `811b872`（四份文档的提交）做；后面的任务在派出之前逐个再核，结果随手补进来。

| 任务 | 共用的文件或接口 | 核对的结果 |
|---|---|---|
| 1 → 3 | `FieldCipher` 和 `User.phone` 的属性转换器怎么拿到它 | 一致。`BeanContainer` 这条路试通了：Hibernate 7.4 的 `AttributeConverterBean` 经 `ManagedBean.getBeanInstance()` 取转换器实例，Spring Boot 4.1.4 自动注册 `SpringBeanContainer`、Spring 对只有一个带参构造器的类自动注入（Task 1 的集成断言走这条路做了一次加解密往返，见 Task 1）。转换器随 `User.phone` 真正读写的验证是 Task 3 的 ENC-D01、ENC-D02 |
| 1、2 → 3、4 | 迁移的编号和 `FamiliesMigrationTest` FAM-D01 的连续性断言 | **发现一处要改**：计划把审计约束的放宽编成 `V0024` 放在 Task 3、微信建表编成 `V0023` 放在 Task 4，落地次序和编号相反，而 FAM-D01 要求正式目录的版本恰好是 0001 到 N、没有空洞——对调：审计 `V0023`（Task 3）、微信 `V0024`（Task 4）；设计 3.1、3.2、5.5 节和决策 07、14 的“影响”随文档同步更正（Task 12） |
| 2 → 3、5 | `VerificationCodeRepository.recordFailedAttempt` | **发现一处要改**：设计 1.2.3 节的签名 `(UUID id)` 没有时刻，和同一节“到 5 次把 `consumedAt` 置为 `now`”、1.6 节“计数加一是单条 `UPDATE`、不靠读出来改回去”对不上——签名加 `Instant now`，一条语句加一并到阈值置时刻，阈值从聚合的常量取；设计随文档同步 |
| 2 → 3、4、5 | 测试取码接口的登录要求 | **发现一处要改**：测试代码里的 `TestEndpointsSecurity` 对 `/api/v1/test/**` 全放行、排在主过滤链之前，集成测试的上下文里新接口 `GET /api/v1/test/sms/latest-code` 就免登录了，和设计 2.4 节“要登录”相反、BND-I02 的 401 那行跑不绿（生产镜像和持续集成的整套环境没有这个测试配置，走主过滤链）——Task 2 把它的 `securityMatcher` 收成 `TestControllers` 自己的五个路径；`PasswordChangeRequiredFilter` 是 Servlet 过滤器、不受影响，BND-I03 的“取码 403”成立 |
| 1、2、3、4 | 写死清单里计划没点名的三处 | 一致，派前补进任务说明：`ExchangeRatesMigrationTest`（CUR-D01）钉着正式目录迁移的上限，每个加迁移的任务跟着加一；`OperatorCommandIntegrationTest` 的命令上下文绕过 `@IntegrationTest`、要手工给密钥的公开假值；`expected-columns.csv` 的列按 `ordinal_position` 逐行比，新增的行按 DDL 的次序落（不按列名排序） |
| 3 → 4 | 异常类和错误码 | 设计 1.8 节的清单漏了 `ACC_SMS_SEND_FAILED` 的异常类；`User.bindWechat`、`unbindWechat` 在 Task 3 建，它们的两个异常类计划放在 Task 4——Task 3 一共建 10 个（微信的 `WechatTakenException` 留给 Task 4），错误码也加 10 个；设计随文档同步 |
| 3、4、5 | 契约清单的数量 | 一致。计划里各任务写的“现值加 N”是从 F-005 的 54 起累计算的（55、58、61、63），每个任务在上一任务的基础上加 |
| 4 | 用例 BND-C02 的步骤和预期 | **发现一处要改**：步骤写“各自的 code 与 state”，预期却是“恰好一个 bound、另一个 taken”——替身里各 code 各派生 openid（BND-U06），各自的 code 撞不到 `wechat_openid` 的约束、两个都会 bound；改成“甲的 code 配甲的 state、甲的 code 配乙的 state”（同一个 code 换出同一个 openid），用例随文档同步 |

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

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者独立重跑全量两次、裁决了转换器的装配方式
- **时间**：2026-12-30 04:05 到 04:35
- **提交**：`5c67bd4`（实现）、`6ba0b30`（评审后的修复轮）
- **测试的命令和结果**：实现者：新测试 28 条先红后绿（红是编译期找不到待写的类），`./gradlew spotlessApply check` 148 个测试类、1656 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：148 类 1656 条、修复后 149 类 1657 条，都是 0 失败，结果文件的时间戳（04:19、04:32）确认测试重新执行过，架构规则和领域类的覆盖率门槛都通过（`PhoneNumber` 分支 100%；整体行 98.1%、分支 94.7%）
- **评审结果**：一轮修复后通过，复审五条全部解决、没有新问题。重要 1 条（两路都指出）：转换器的 javadoc 说“Spring 在无参加带参两个构造器里选带参的那个”不成立——Spring 对这种类按无参构造器实例化，实际走的是静态持有者，“构造注入”没有发生。控制者反编译核实：Hibernate 7.4 的 `AttributeConverterBean` 经 `ManagedBean.getBeanInstance()` 取转换器实例（`BeanContainer` 这条路是真的），Spring 的 `determineCandidateConstructors` 只在“声明的构造器恰好一个且带参数”时自动注入。裁决：只留 `(FieldCipher)` 一个构造器、删掉静态持有者和装配里的 `configure` 调用；把只查容器类型的测试换成走 `ManagedBeanRegistry.getBean` 那条路、做一次加解密往返的集成断言（`PhoneNumberCipherConverterIntegrationTest`，钉计划步骤第 2 条“先试 BeanContainer”的结论）。轻微 3 条已改：两处断言刚生成的标识非空的噪音；`ofE164` 那条测试的编号标签改成设计 1.3 节；BND-D01 末句“密文列不设约束”补了直接断言。轻微 3 条接受不改：compose 的 `FIELD_ENCRYPTION_KEY_VERSION` 裸透传照设计 5.2 节（未设时容器拿到空串、属性绑成空、构造归一成 1，评审逐步核过；持续集成和测试服务器的环境文件都显式给 1）；`previousKeys` 和当前版本重复时当前密钥覆盖（M1 单密钥）；Logback 的掩码注册没有专门的断言（`TestLogs` 取的是原始消息、不经过 pattern；Task 3 的 VC-I06 用真实装配的编码器钉）。实现者提的四个担心评审逐个核过：`expected-columns.csv` 的新行按 DDL 次序落是对的（结构测试按 `ordinal_position` 逐行比，控制者的任务说明里“照列名排序”写错了）；两个计划没点名的写死清单（见“开工前的核对”）改动必要；测试密钥三处同用设计 5.2 节写明的公开假值
- **和计划不一致的地方及原因**：① 属性转换器只留构造注入，没有静态持有者（计划写“`BeanContainer` 试不通时的静态持有者”——试通了）；② 计划没点名的两处写死清单跟着改：`ExchangeRatesMigrationTest` 的迁移上限 20 改 21、`OperatorCommandIntegrationTest` 的命令上下文给密钥的公开假值；③ `keyVersion`、`previousKeys` 缺配置时构造归一成 1 和空映射（计划让执行时验证）；④ `application-test.yml` 的 `field-encryption` 并进已有的 `security` 块（同一个键不能出现两次）
- **遗留的问题**：无

### Task 2

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者裁决了依赖的两处排除、独立重跑全量两次
- **时间**：2026-12-30 04:37 到 05:20
- **提交**：`29cff6e`（实现）、`880ce42`（评审后的修复轮）
- **测试的命令和结果**：实现者：先红后绿（红是 68 个编译错误），`./gradlew spotlessApply check` 154 个测试类、1672 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：修复前后都是 154 类 1672 条、0 失败，结果文件的时间戳（04:59、05:15）确认测试重新执行过；修复后 `VerificationCode` 的分支覆盖 100%，整体行 97.9%、分支 94.5%
- **评审结果**：一轮修复后通过，复审七条全部解决、没有新问题。B 路通过（轻微 5 条，3 条已改：淘汰后补一个中间号码的断言、删一条重言的“实现了两个端口”测试、失败计数后 `consumed_at` 仍空补了直接断言）。A 路重要 1 条：SDK 的 `Client` 还在 `AliyunSmsGateway` 里、装配没有按任务说明把真实现包在外层，报告也没申报偏差——修法是新建 `AliyunSdkSmsSender` 收拢 `Config` 和 `Client` 的构造、窄接口提成公开接口、网关类只剩映射和异常翻译。控制者自查两处：锁文件里混进了 JaCoCo 的代理（`com.aliyun:credentials-java` 的 POM 把它声明成 compile 依赖，会打进生产 jar；实现者和评审都当成既有噪音）——第二个 exclude；`VerificationCode` 的分支覆盖 9/10 正好贴着 90% 的门槛（`isNew()` 的 false 分支）——VC-D02 补一步盖住。A 路的轻微采纳 3 条：两条单语句更新补刷 `updated_at`；`FixedSmsGateway.send` 的写入包进监视器（并发下覆盖和淘汰交错会让一个键永远淘汰不掉）；`SmsConfig` 收成两个 bean、一个实例，去掉三个名字加 `@Primary`。接受不改的轻微：取码控制器用 `@Pattern` 加字符串拼接做规范化（见下）；`ApiEndpointsIntegrationTest.requestIdTravelsWithTheResponse` 现在走 401 的路径（它断言的是 requestId 回带、与状态码无关）；取码接口查不到时的文案和几条 WARN 的措辞是新写的
- **和计划不一致的地方及原因**：① 新依赖加两处 exclude：`pull-parser`（它的 jar 带 `javax.xml.parsers.SAXParserFactory` 的服务声明，ServiceLoader 选中它顶掉 JDK 的解析器，Logback 设不了安全 feature、整个应用的 XML 解析都废——实现者按任务说明停下来报、控制者查过缓存里各 jar 的服务声明后裁决只排这一个）和 `org.jacoco.agent`（见上）；决策 09 的“影响”随文档同步补一句。② 取码接口的规范化不经 `PhoneNumber`：`ArchitectureRules` 的“接口层不碰领域模型”不许接口层用放行名单外的值对象（名单只有 `TransactionFilter`），控制者的任务说明漏对了这条规则；改成 `@Pattern` 保证形状后补国家码，行为不变、VC-I01 从接口层钉。③ 仓储的 `recordFailedAttempt(UUID id, Instant now)`、`TestEndpointsSecurity` 收窄成 `TestControllers` 自己的五个路径（两处见“开工前的核对”）；`ApiEndpointsIntegrationTest.unknownPathGets404` 因此改成带会话发（未登录访问未知路径现在是 401，由 BND-I02 钉）。④ 计划没点名的写死清单跟着改：`ExchangeRatesMigrationTest` 的迁移上限 21 改 22。⑤ `FixedSmsGateway` 用 `ConcurrentHashMap` 加 `ArrayDeque` 记发出的次序（设计只点了前者，淘汰最早发出的需要次序）；`failNextSend()` 的单元用例先于 VC-I07 落在单元层。⑥ 两个单语句更新（消费、失败计数）同时刷新 `updated_at`
- **遗留的问题**：设计 1.4 节“阿里云适配器收在窄接口后面”的类名（`AliyunSmsSender`、`AliyunSdkSmsSender`）在文档同步时补上

### Task 3

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者裁决了实现者的三处裁量、独立重跑全量三次、亲手改了四行注释和两个显示名
- **时间**：2026-12-30 05:22 到 06:28
- **提交**：`ae0ab21`、`dc9ec7b`（实现——控制器在第一个提交里漏了 `git add`，补了一个提交）、`c7f233f`（评审后的修复轮）、`42f23cb`（控制者改注释和显示名）
- **测试的命令和结果**：实现者：先红后绿，`./gradlew spotlessApply check` 159 个测试类、1717 条通过。控制者三次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：修复前、修复后、改注释后都是 159 类 1717 条、0 失败，结果文件的时间戳（06:02、06:20、06:28）确认测试重新执行过；修复后整体行 97.8%、分支 94.4%，领域层有分支的类 27 个都在 90% 以上（最低 `MemberProfile` 95.8%）
- **评审结果**：一轮修复后通过，复审九条全部解决、没有新的严重或重要问题。B 路通过：30 条用例逐句有落点，轻微 6 条（C03 的允许码少一个可达的取值、ENC-D01 缺两个字面断言、BND-I08 的失败行没断掩码、`save` 的 flush 没有测试钉、发码路径的 INFO 日志、`AccountMaintenanceJobsTest` 往新构造器传 7 个 null）。A 路重要 1 条：BND-C03 失败方的允许码集合漏了两个真并发下可达的取值（`findById` 在先到者提交之前、查重在之后 → `ACC_PHONE_TAKEN`；`findById` 在提交之后 → `ACC_PHONE_ALREADY_BOUND`），持续集成里会间歇性红；BND-C01 反倒多含一个不可达的 `ACC_VERIFICATION_CODE_REVOKED`（甲自己的行不会被别人消费，`findLatestUsable` 对甲总有一行可用）——控制者按编排的检查次序自己推了一遍，两路的分析都对。实现者申报三处裁量，裁决：① `User.phone` 的属性转换器改成 `@Converter(autoApply = true)`、实体上不写 `@Convert`——采纳：`ArchitectureRules` 把注解里的类引用算成领域层对基础设施的依赖，不改规则的前提下这是唯一解，全库只有 `User.phone` 一处用 `PhoneNumber`，ENC-D01、D02 证明生效；② `UserRepositoryImpl.save` 里加 `entityManager.flush()`、捕获留在落库方法里——**回退**，捕获挪到编排层 `AccountSecurityService.bindPhone`：用例原文 BND-U08 的落点本来就是编排层，先例 `AuthService.register` 是编排层围着事务方法捕获提交时冒出来的违例（ACC-I58 真并发注册钉着这条路），不给共享的 `save` 加提前写出的契约；③ 60 秒窗口的计数起点挪后一微秒——采纳：仓储的计数含边界、应用时钟截断到微秒，严格等价于左闭右开，VC-I02 钉住恰好 60 秒。轻微采纳：约束测试的清理补 `phone_bound_at`、`BoundPhoneAccounts` 的 javadoc 收成 11 位、ENC-D01 的两个字面断言、BND-I08 失败行的掩码。接受不改：`UserService.register` 的 javadoc（回退之后仍然准确）、INFO 日志、7 个 null。复审指出两处注释漂移（替身的 javadoc 还提已删的开关、搬过去的用例注释里“经接口不可达”和改正后的 C01 注释矛盾）和两条显示名还钉着 INVALID，控制者改掉
- **和计划不一致的地方及原因**：① 迁移编号对调、② 异常类建 10 个（都见“开工前的核对”）；③ `autoApply`、捕获的位置、加一微秒三处见上；④ 并发用例失败方的错误码按可达分支改正：BND-C01 是 `ACC_VERIFICATION_CODE_INVALID` 或 `ACC_PHONE_TAKEN`，BND-C03 是 `ACC_VERIFICATION_CODE_INVALID`、`ACC_VERIFICATION_CODE_REVOKED`、`ACC_PHONE_TAKEN`、`ACC_PHONE_ALREADY_BOUND` 四个之一——用例原文都只写了 INVALID，随文档同步；⑤ BND-U08 的单元用例落在 `AccountSecurityServiceTest`（用例原文的落点），计划写“翻译写在落库方法里”；⑥ `RateLimitResponses` 抽出（计划没点名）：两个限流过滤器共用 429 的写出，逐字搬、不是复制；⑦ 三个集成测试类在 `@BeforeEach` 清本 feature 自有的表（`verification_codes` 全表、`users` 的手机号三列），审计断言按新造用户的标识计数；⑧ 计划没点名的写死清单：`ExchangeRatesMigrationTest` 的迁移上限 22 改 23；⑨ 发码路径加一条 INFO 日志（VC-I06 的掩码断言需要日志源，运维也需要）
- **遗留的问题**：“429 先于 403”的过滤器次序没有直接的测试，Task 4 落 BND-I18 时补一步。用例文档有三处要跟着改——BND-U08 的前置（“用户仓储替身在保存时抛”改成“`UserService` 的替身从 `applyPhoneBinding` 抛违例”）和末句（“这个分支经接口不可达”不成立：真并发撞约束时可达，只是 BND-C01 钉不到它）、BND-C01、BND-C03 的预期码——都是已确认文档的改动，列成提案等用户确认后再改，和设计 1.3 节（`@Convert` 改 `autoApply`）、1.6 节（翻译的位置）、决策 06 的“影响”一起在 Task 12 同步

### Task 4

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者定了四处执行期的设计澄清、独立重跑全量两次
- **时间**：2026-12-30 06:30 到 07:18
- **提交**：`2554b74`（实现）、`9616da4`（评审后的修复轮）、`62e1fbf`（控制者改测试辅助的一处）
- **测试的命令和结果**：实现者：先红后绿（红 A 运行时 5 条失败——写死清单；红 B 编译期 156 个找不到符号），`./gradlew spotlessApply check` 第一轮红在覆盖率（`WechatAuthState` 分支 0.83，`isNew()` 的 false 分支没盖到），照 VC-D02 补断言后 164 个测试类、1742 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：修复前 164 类 1742 条、0 失败，修复后 165 类 1751 条、0 失败；结果文件的时间戳（06:53、07:08）确认测试重新执行过。修复前整体行 97.6%、分支 93.3%，领域层有分支的类 28 个都在 90% 以上（`WechatAuthState` 分支 100%）；新代码里 `WechatOpenPlatformGateway` 分支 58.3%、`WechatConfig` 行 45.5%、`AccountSecurityService` 分支 88.0%——修复轮补直接用例后 整体行 97.8%、分支 94.1%，`WechatOpenPlatformGateway`、`WechatConfig`、`WechatAuthStateRepositoryImpl` 的行和分支都是 100%，`AccountSecurityService` 行 98.6%、分支 94.0%
- **评审结果**：两路评审都通过；一轮修复后复审 十条全部解决、没有新的严重或重要问题（一条轻微：合并后的测试辅助对缺参数回 null，控制者改回抛错）。B 路：16 个用例条目逐句有落点，轻微 8 条（BND-I14 的两处断言、BND-U05 缺 40163 的 WARN 正断言、BND-I17 缺“数据不变”的显式断言、BND-U07 的反射扫描只扫了 String 字段、BND-D02 的一处注释、一条用例外的支撑用例）。A 路：主代码逐项对得上设计和任务说明，轻微 4 条（BND-I14 ④ 的 `consumed_at`、三个端点的注解口径、测试里两份地址解析、yml 的一处注释）；控制者点名的五个疑点都有结论——用户已绑微信走 `failed` 符合设计 2.2 节（`taken` 只给“已被其它账号使用”）；“消费在换取之前”与设计一致、缺参在一切之前不碰库；没有用户可触发的 500（`state` 任意串都算得出散列、重定向地址只由配置值拼成）；compose 的缺省在 Task 11 加 `.env.ci` 的键之前指向本机前端地址（端到端不碰微信，无害）；`RestClient` 的请求行日志在 DEBUG 级，不泄 secret。控制者另从覆盖率报告看到新代码有几条分支没有任何测试走到（编排层四条竞争分支、网关三条防御分支、装配的分支），一并进修复轮。实现者申报六处，裁决：`@PreUpdate` 是任务说明写错了（实体不持时钟，照先例对）；回调端点的 `@ApiResponse(302)` 保留（九条接口里唯一成功是 302 的）；`ACC_WECHAT_TAKEN` 的位置对（说明误写成 Task 3 已建）；`startWechatBinding` 用不到的 `client` 参数保留（和 Task 3 的 `sendPhoneCode` 同形）
- **和计划不一致的地方及原因**：① 迁移编号 V0024（见“开工前的核对”）；② `WechatProperties` 放 `account/application`（计划写 `account/infrastructure/client`）：编排层拼回跳地址要读 `publicBaseUrl`，`ArchitectureRules` 不许应用层依赖基础设施；两个配置 record 的 `toString` 掩码（`SmsProperties` 顺手加）；③ compose 里 `APP_WECHAT_PUBLIC_BASE_URL` 带缺省，不按设计 5.2 节“裸透传”——compose 对未设的变量传空串，经宽松绑定会盖掉 yml 的缺省、回跳成了相对路径；④ 编排的形状是执行期定的：`startWechatBinding`、`completeWechatBinding`（抛 `WechatTakenException`，空返回是“没有完成绑定”）、`wechatCallbackRedirect`（缺参不碰库；`WechatTakenException` 翻成 `taken`、`WechatAlreadyBoundException` 翻成 `failed`）、`unbindWechat` 照 `unbindPhone`；⑤ BND-U08 的微信那一半照手机号的位置（编排层围着落库事务捕获）；⑥ BND-C02 的步骤有笔误，测试按“同一个 code 配各自的 state”写（见“开工前的核对”）；⑦ BND-I18 补一步“临时密码用户第 11 次 429”（钉 Task 3 评审指出的“429 先于 403”的过滤器次序）；⑧ 04:31 的清理任务改名 `purgeExpiredVerificationCodesAndAuthStates`、两次删除合并一条 INFO；⑨ 回调端点加 `@ApiResponse(302)`，契约里回调的响应是 302 而不是缺省的 200；⑩ `ACC_WECHAT_TAKEN` 是本任务加的（计划以为 Task 3 已建），插在设计 2.5 节的位置；⑪ 写死清单里计划没点名的：`SchemaMatchesDesignMigrationTest` 查询用的 `TABLE_LIST` 字符串、外键计数的注释
- **遗留的问题**：用例文档两处要改——BND-C02 的步骤（“各自的 code 与 state”撞不到约束）、BND-I14 的“四次的 `wechatBound` 都是 false”（③ 的第一次回调是成功绑定）——列成提案等用户确认后再改；设计 1.8 节的包结构（`WechatProperties`）、5.2 节 compose 的透传口径、决策 07 的“影响”（迁移编号）随 Task 12 同步；持续集成的 `.env.ci` 还没设 `APP_WECHAT_PUBLIC_BASE_URL`，Task 11 加

### Task 5

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者定了两处执行期的裁决（仓储加 `findLatest`、失败审计的口径）、独立重跑全量两次
- **时间**：2026-12-30 07:18 到 08:17
- **提交**：`4113087`（实现）、``057b791`（评审后的修复轮）、`c2ce591`（控制者按复审的轻微观察改的一行）`（评审后的修复轮）
- **测试的命令和结果**：实现者：先红后绿（红 B 编译期 146 个找不到符号，红 A 是契约测试在导出前的预期失败），`./gradlew spotlessApply check` 167 个测试类、1791 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：修复前 167 类 1791 条、0 失败，修复后 167 类 1791 条、0 失败；结果文件的时间戳（08:04、08:13）确认测试重新执行过。整体行修复前 97.9%、修复后 97.8%，分支修复前 94.3%、修复后 94.2%（两次之间生产代码没变）；领域层有分支的类 28 个都在 90% 以上；`PasswordResetService` 分支 100%（没盖的两行是散列的防御 catch）、`RateLimitFilter` 100%、三个新 DTO 100%
- **评审结果**：两路评审都通过；一轮修复后复审 复审通过：五条都已解决（次序断言在循环内、7 个字符那行的错误码和明细、RST-I09 的 JDBC 断言、RST-I13 按盲索引计数、审计辅助的注释）；一条轻微观察——RST-I13 里乙的号码写成了字面量、夹具改号时断言会空转——控制者直接改成引用夹具常量（`c2ce591`，单独跑那个测试类 15 条通过，全量随 Task 6 再跑）。B 路：19 条用例逐句有落点，重要 1 条——弱口令的表驱动里次序表的清空在循环内、断言在循环外，四个 case 只有最后一个有“口令规则在查用户之前抛”的直接证据（RST-U02 的防枚举钉子）；轻微 3 条（RST-I09 缺验证码行未消费的 JDBC 断言、RST-I13 按全表计数、审计辅助的前提没写进注释）。A 路：编排次序、防枚举的字节级同形、限流装配逐项符合，散列和配额的代码和 `AccountSecurityService` 逐字一致；轻微 2 条（一处只断言了异常基类、一处 javadoc）；控制者点名的五个疑点都有结论——没绑定用户的失败审计按“有 id 就传”落且单元用例钉住；`findLatest` 的分界对四种行（输错作废、恰好过期、成功后消费、从没发过）都对，阈值取 `VerificationCode.MAX_ATTEMPTS`；两个地址限流器分开、有专门的用例；RST-I08 的“①②③④全程密码没有变”对④（本身含一次成功重置）读不通，是用例原文的笔误；实现者中途遇到的一次 `LedgerEndpointsIntegrationTest` 全类都是 4 开头的错误状态 在改动里找不到能波及的机制，控制者的独立全量没有复现。实现者申报五处，裁决：三处按可执行语义落的都认可（RST-I08 的旧口令断言放在③之后④之前、RST-I10 的临时密码账号先绑定再经仓储标旗标、审计的 `userId` 按说明第 4 条）；散列的防御 catch 不测（照前几轮）；`UserService` 既有两处分支没盖留给 Task 7 的整体门槛
- **和计划不一致的地方及原因**：① **仓储加 `findLatest`（不看可用性）**——设计 1.5 节只写“第 5 次之后抛 REVOKED”，没写怎么和“过期”“重放”分开（三种情形 `findLatestUsable` 都是空）；没有可用的行时再查 `findLatest`，`attemptCount >= MAX_ATTEMPTS` 是输错作废 → `ACC_VERIFICATION_CODE_REVOKED`，否则 → `ACC_VERIFICATION_CODE_INVALID`（RST-I07 ②、I08 ②③④ 的要求）；设计 1.2.3、1.5 节随文档同步；② **失败审计的口径**：验证码校验失败的所有情形都记 `PASSWORD_RESET_BY_SMS`/`FAILURE`（用户不存在时 `userId` 为 null、`target` 是输入的用户名），口令规则的错误不记——没走到验证码，设计 5.5 节没写清；③ `applySmsPasswordReset` 的签名带 `username`（审计对象的来源；计划原文没有这个参数）；④ 计划里的“加 `deleteVerificationCode`”过时（Task 2 已建）；⑤ 发码和提交里的配额核对、散列算法在 `PasswordResetService` 里各复制一份私有的（设计 1.8 节没有抽公共组件，60 秒窗口照 Task 3 的裁决加一微秒）；⑥ `RateLimitFilter` 的构造器加两个参数（计划没点名，`RateLimitFilterTest` 两处直接构造的跟着改）
- **遗留的问题**：用例文档一处要改——RST-I08 的“密码在①②③④全程没有变”改成“①②③（④之前）没有变”——列成提案等用户确认；设计 1.2.3、1.5、5.5 节随 Task 12 同步。实现者中途的一次 `LedgerEndpointsIntegrationTest` 全类都是 4 开头的错误状态（单独跑和整套重跑都绿）记在这里，以后的运行再出现就查

### Task 6

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者定了三处执行期的裁决（`page` 的上限、`Host` 解析的边界、前端生成的类型留给 Task 8）、独立重跑全量两次
- **时间**：2026-12-30 08:20 到 09:11
- **提交**：`19b9716`（同源校验按 `Host`、镜像缺省的配置、持续集成里那步的注释）、`f9b429b`（昵称按码点、服务端的顺手改四件、九条接口的错误响应声明）、`7123b06`（评审后的修复轮）、`3667f4b`（控制者按复审的观察改的一处声明）
- **测试的命令和结果**：实现者：先红后绿（红：HRD-U02 两行、HRD-I01、`page=10001`、`*/*` 53 处、IPv6 工具编译期找不到符号；HRD-U01 只有 ④ 红——见下面第 ③ 条），`./gradlew spotlessApply check` 168 个测试类、1810 条通过。控制者两次独立重跑 `./gradlew spotlessCheck cleanTest check jacocoTestReport`：修复前 168 类 1810 条、0 失败，结果文件的时间戳 08:44 、09:04 确认测试重新执行过；修复后 169 类 1828 条、0 失败。整体行 97.7%、分支 93.7%（Task 5 后是 97.8%、94.2%，降的是新加的解析代码的边界分支），领域层有分支的类 28 个都在 90% 以上（最低 95.8%）；`User` 100%；`SameOriginRequestFilter` 分支 82.1%、`IpAddresses` 86.7%、`OpenApiConfig` 81.2%——没盖的是 `Host` 和 IPv6 解析的边界分支，修复轮补了直接用例 （修复后 `IpAddresses` 96.7%、`SameOriginRequestFilter` 91.5%；`OpenApiConfig` 的 70.8% 是两个定制器的空值防御分支，`config` 包不在类级规则里）；`3667f4b` 只改一处注解，导出的契约不变，单独跑了 `OpenApiContractTest` 7 条通过，全量随 Task 7 再跑
- **镜像的验证**（部署面，没有自动化用例，MAN-42）：本机真实构建成功（约 6 分钟，构建段在容器里跑 Gradle）；`docker inspect` 的环境变量里有 `SPRING_PROFILES_ACTIVE=test`；不带任何环境变量裸跑，容器退出（exit 1）、日志里 `test` 配置生效，第一处失败是数据库连接（`DB_URL` 有缺省值）；实现者起了自己的一次性替身库重跑取证，服务倒在 `FIELD_ENCRYPTION_KEY` 的 Base64 校验（消息点名环境变量；Spring Boot 的 Binder 对解析不了的占位符是原样留下再交给属性类的，Task 1 的实现行为）——起不来且给出明确原因，符合决策 12；替身库、网络、镜像都清掉了。“编排起的环境照常健康”留给 Task 11
- **评审结果**：A 路：需要修——重要 1：`openapi.json` 重导出后十个加了错误声明的接口丢了推断的 200 成功响应（springdoc 见到 `@ApiResponses` 就不再推断、把返回类型的 schema 塞给最后一个没写 content 的声明），七个 429 挂上了成功响应的 schema，实现者报告里“差异只含预期内容”核漏了，控制者对着契约文件核实属实；轻微 4（端口认非 ASCII 的数字、`ErrorDetail` 的属性没标必填、没盖的解析边界、报告一处措辞）。B 路：通过——HRD-U01、U02、I01 和 `page` 越界逐句有落点，先红后绿的证据都红在预期的地方；重要 2（都是控制者在覆盖率报告之后点名的边界行）；轻微 5。控制者点名的疑点都有结论：①在旧实现下不红是 Spring 7 的 mock 让 `serverName`/`serverPort` 跟着 `Host` 头走（独立环境里只有 ④ 能区分新旧实现）；ACC-I55 的断言改得对；`ErrorResponse` 四个字段必填属实（`RequestIdFilter` 对每个请求设置标识）；镜像验证满足决策 12；媒体类型的定制器本身正确。一轮修复后复审：复审通过——五条都已解决（十个接口的成功响应和修复前逐字一样、422/429 都引用 `ErrorResponse`，两条新断言的检出力核过；`ErrorDetail` 的必填、端口的 ASCII 数字、解析边界的十六行、报告的三处更正）；范围之外的观察一条——注册接口的 201 没写 content、靠同一个机制——控制者直接改成显式声明（`3667f4b`）
- **和计划不一致的地方及原因**：① **`page` 的上限定成 10000**（设计只说“照 `pageSize` 上限的先例加服务端上限”，没给数字；防的是无意义的超大页码扫库），落点是 `TransactionEndpointsIntegrationTest` 的 TXN-I08（计划写的 `TransactionControllerValidationTest` 只测请求体的约束），明细码是 `MAX`；② **IPv6 来源地址的压缩是一个小工具加测试**（设计第 6 章第二张表写“一行改动”——Java 的 `InetAddress.getHostAddress()` 不压缩零，要按 RFC 5952 自己压；输入不含冒号不进 `InetAddress.getByName`、不做 DNS 解析；IPv4 映射的写法 Java 解析成 4 字节、原样返回）；③ **HRD-U01 的①（同源 8088 放行）在独立环境里旧实现下不红**：Spring 7 的 `MockHttpServletRequest` 让 `getServerName()/getServerPort()` 跟着显式设置的 `Host` 头走，旧实现在反向代理后面误拒的场景（`serverPort` 和 `Host` 解耦）在独立环境里复现不了；能区分新旧实现的只有 ④（`Host` 缺失：旧实现放行、新实现 403），①的注释写明它钉的是新实现的规则；④ **现有的两条独立环境用例补了 `Host: localhost` 请求头**（`originIsComparedWhenFetchSiteAbsent` 同源放行的那三段、`originWithUnknownSchemeAndOmittedPortIsRejected`——让 403 继续来自“wss 没有默认端口”的原意），期望不变；集成侧不用改（真实 HTTP 服务，`java.net.http.HttpClient` 自动带 `Host`）；⑤ **`ErrorResponse` 的四个字段标了必填**：它被 `@ApiResponse` 引用后成了契约里的 schema，`OpenApiContractTest` 既有的“每个属性都在 required 里”规则要求如此；四个字段在真实响应里都出现（`details` 空时是 `[]`，`requestId` 由 `RequestIdFilter` 对每个请求设置）；⑥ **`OpenApiContractTest` 多了一条断言**（响应的媒体类型只有 `application/json`；端点清单不变、63）；⑦ **ACC-I55 的断言随日志降级改了**（`SessionAuthenticationIntegrationTest.malformedTokensGet401Not500`：`anyMatch(WARN)` → `noneMatch(WARN)`）——控制者派前搜测试引用时搜漏了这条间接钉级别的用例；⑧ **前端生成的类型没有重新生成**：分支上它从 Task 2 起就没跟上 `openapi.json`，持续集成的前端检查（`pnpm gen:api:check`）此刻在分支上是红的——计划第 62 行安排 Task 8 统一跑 `pnpm gen:api`，Task 8 收口时必须绿；⑨ `Host` 解析的边界按说明：缺失、空白、夹空白、端口不是数字、方括号不配对按跨站，单标签的主机名合法，不按“是不是注册域名”卡；⑩ `ErrorDetail` 的三个属性在契约里标了必填（走 `OpenApiConfig` 的定制器，领域类不挂接口文档的注解；契约测试的规则扩到它）；⑪ `Host` 的端口只认 ASCII 数字（原来全角和阿拉伯-印度数字也会被当成端口）；⑫ 修复轮给 `OpenApiContractTest` 加了两条防回归的断言（每个操作都有成功的响应、422/429 引用 `ErrorResponse`）
- **遗留的问题**：F-001 的用例 ACC-I55 原文“日志里有一条 warn”随 F-002 遗留第 15 条的降级过时——列成提案等用户确认；设计第 6 章第二张表“一行改动”的说法随 Task 12 同步；MAN-42 核对镜像时要知道裸跑先看到的是数据库连接失败，缺键的错误要有库才浮出来；`UserService` 既有的两处分支没盖住（不影响 Task 7 的两条规则）

### Task 7

- **执行人**：子代理（实现者一个、评审者一个——没有新主代码和新用例，评审只一路），控制者独立重跑全量一次
- **时间**：2026-12-30 09:13 到 09:16
- **提交**：`6b669c2`（整体覆盖率的门槛）
- **测试的命令和结果**：实现者先红后绿地证明规则真的接上了——把两条 `minimum` 临时改成 0.999 跑 `jacocoTestCoverageVerification`，`BUILD FAILED`、点名 `Rule violated for bundle family-finance-api: lines covered ratio is 0.978, but expected minimum is 0.999`（分支同）；改回 0.90 / 0.80 再跑通过（任务真执行了，不是 `UP-TO-DATE`）。`./gradlew cleanTest spotlessCheck check jacocoTestReport`：实现者 169 个测试类、1828 条、0 失败；控制者独立重跑 169 类 1828 条、0 失败，结果文件的时间戳 09:19 确认测试重新执行过，`jacocoTestCoverageVerification` 在全量里执行并通过。整体行 97.8%、分支 94.0%；领域层有分支的类 28 个、最低 95.8%。两条规则（领域层类级分支 0.90、整体行 0.90 分支 0.80）由 `check` 直接强制，持续集成的接口服务任务跑的就是 `check`
- **契约清单的核对**：`FEATURE_ENDPOINTS` 63 条、`@DisplayName` 63，九条新路径（发绑定码、绑定、解绑手机号、发起授权、回调、解绑微信、发找回码、提交重置、测试取码）逐条对设计都在；Task 6 修复轮加的两条断言在；`openapi.json` 重导后没有差异；分支起点以来测试里新增的行搜五种取时调用零命中
- **评审结果**：单路评审通过——规则和说明逐字一致、原有的规则没动，`check` 的依赖核过（持续集成的接口服务任务跑的就是 `./gradlew check jacocoTestReport`），红绿两次和全量的日志逐条对得上，契约清单 63 条和九条新路径逐条数过，可空字段的说法属实、同意不加专项断言，时钟搜索自己跑了一遍零命中；轻微 1（实现者的全量日志开头被截，数字只能溯源到结果文件——以后留完整输出）
- **和计划不一致的地方及原因**：① **单路评审**——这个任务只有一条构建规则和四项核对，没有“测试对用例”的维度；② 控制者的说明里“可空字段的 anyOf 规则”写得不准（实现者指出）：`UserResponse.phone`、`phoneBoundAt`、`PasswordResetCodeResponse.phoneMasked` 是字符串字段，契约里是 `type: ["string","null"]`，不是 anyOf 改写管的对象引用；不加专项断言（3.1 的类型数组就是可空字符串的写法，前端生成器直接认；加了就是新用例）
- **遗留的问题**：`UserService` 既有的两处分支没盖住（不影响两条规则）；《测试规范》第 2 章第 3 条那句随 Task 12 同步（设计第 6 章的清单已列）

### Task 8

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者在真实应用里核出评审没抓到的一处（回跳提示一闪就没），独立重跑前端七个命令两次
- **时间**：2026-12-30 09:22 到 10:05
- **提交**：`4a34173`（账号安全页：手机号、微信两项和当前用户的新字段）、`66b57cf`（评审后的修复轮）
- **测试的命令和结果**：实现者先红后绿（红：`UserMenu` 的新断言在改名前找不到“账号安全”、重写后的页面测试两条新断言挂、四个新组件的测试文件导入失败；绿：目标六个文件 18 条）。`apps/web` 的七个命令（`format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`）：第一轮实现者和控制者各跑一遍，88 个文件、629 条，退出码都是 0；修复轮实现者和控制者又各跑一遍，89 个文件、643 条（新增文件 `phone-display.test.ts`，净增 14 条），退出码都是 0。`gen:api:check` 是**分支上第一次绿**——`types.gen.ts` 在这个任务里按契约重新生成并随实现提交（纯新增 324 行、0 删），之前持续集成的前端检查在分支上是红的（计划第 62 行的安排）；它比对的是 HEAD，所以要在提交之后跑
- **真实应用核对**（接口 8080 是 F-006 的 jar、前端 `pnpm dev` 在 3000）：实现者两轮各走一遍（未绑定的形态、用户菜单里的“账号安全”、替身发码后绑定 `13900000002`、经替身网关绑定微信、解绑手机号错密码落框下、只启用人民币账本的首页；修复轮加了“绑定 → 解绑”不刷新的连续操作）。控制者另注册一个账号，在修复轮之后自己走了：`?wechat=taken` 打开——提示“这个微信已被其它账号使用”留在页面上、地址栏的参数被清掉；同一会话里绑定 `13900000005` 再解绑，手机号一项回到“未绑定”和“绑定”，没有残留的输入框；点“绑定微信”经替身网关回跳，提示“微信已绑定”和“已绑定”标签都在；解绑微信时输 300 个字符的密码——“密码太长”落在输入框下、没有多余的提示条、对话框不关；“取消”让对话框关闭
- **评审结果**：A 路：需要修——重要 1：绑定后在同一会话里解绑，手机号一项渲染的是残留的三步表单（`binding`、倒计时、提示条和表单值只在展开时置位、从不重置），不是“未绑定 + 绑定”；实现者核对时没撞上，是因为绑定和解绑之间隔了整页加载；轻微 5（`ACC_PHONE_ALREADY_BOUND` 时不刷新、绑定提交不清旧提示条、`phone-display` 没有单元测试、三处测试缺口、手机号没有客户端的格式校验）。B 路：需要修——重要 1：两个新表单把 `applyApiErrorToForm` 的 `null`（明细都已落框下）兜底成“请求没有成功”的提示条，每次格式错误都会在落框下的同时多出一条自相矛盾的横幅，现有断言只查明细不在提示条里、挡不住；轻微 2（报告里“夹具没改别的”不准、倒计时到期后的重发没钉）。控制者点名的疑点：倒计时的定时器不泄漏、`router.replace` 清掉其它查询参数可接受、`window.location` 的测试替换不还原无害、会话列表是真实渲染、`.ant-form-item`/`.ant-alert` 的断言有先例——都不用改。控制者在真实应用里核出第三条重要：**`WechatCallbackNotice` 的提示在清参数之后立刻消失**——文案直接从地址参数推导，effect 一挂载就清参数，参数一没提示条就卸载（三种取值都这样）；实现者第一轮报告里注意到了“提示是瞬时的”、当成“刷新不重复弹”的本意，评审者两路都没抓到（单元测试的 `useSearchParams` 替身是静态的）。一轮修复（八条）后复审通过——七条都已解决（表单状态下沉成 `UnboundPhoneForm`、反向流转的测试对旧实现有判别力；`null` 透传和 `ChangePasswordForm` 同构、两条测试补了“请求没有成功”不在的断言；提示存进状态、测试替身随 `replace` 变化；只对 `ACC_PHONE_ALREADY_BOUND` 刷新的理由成立；手机号的规则和服务端同一条正则、`transform` 去空白；补的测试没有恒真断言；报告的更正），修复改动里没有新问题；两处没有测试（`?wechat=` 的未知取值不显示也不清参数——代码核过；提示条的关闭按钮是实现者自加的）
- **和计划不一致的地方及原因**：① **任务原文的“`window.location.href` 跳转”是笔误**，按补充说明和用例评审 T-20 用 `window.location.assign`；② **`ACC_WRONG_CURRENT_PASSWORD` 按错误码显式落到密码框下**：接口对这个码不带字段明细，通用的“对得上字段的明细才落框下”机制只会把它放到提示条，而用例 WEB-U72 和设计 4.2 明文要落框下——组件只对这一个码特判，其余照走通用机制（`ChangePasswordForm` 对同一个码落提示条是 F-001 的既有行为，没动）；③ **手机号加了客户端的格式校验**（计划没提）：正则和文案都与服务端相同，规则带 `transform` 先去掉前后空白再校验（服务端先 trim 再校验），发码和绑定两处都走；④ **`ACC_PHONE_ALREADY_BOUND` 时也刷新**（计划只写了成功后刷新）：这个码表示当前用户的数据已被另一个会话改变；别的绑定错误（号码被别人绑走、验证码错）不刷新；⑤ **回跳的提示存进状态**（设计 4.2 的本意是提示留着、只是地址栏的参数清掉），并加了关闭按钮（实现者自定，采纳）；⑥ **页面测试里原来断言内嵌改密码表单的几行删掉**（WEB-U10 那条）：改密码的入口改成了指向 `/change-password` 的链接卡片，改密码表单的用例留在改密码页的测试里（照任务说明的处置）；⑦ **说明里取码接口的路径以代码为准**（控制者事实文件里写成 `sms/codes`，代码是 `/api/v1/test/sms/latest-code`）；⑧ **修复轮改法**：三步表单和它的状态下沉成子组件，未绑定时以 `user.phone` 为 `key` 渲染——绑定成功后卸载、解绑后重新挂载
- **遗留的问题**：`ChangePasswordForm` 和 `UnbindPasswordModal` 对 `ACC_WRONG_CURRENT_PASSWORD` 的落位不一致（前者提示条、后者落框下）——F-001 的既有行为，整条分支评审时再看；提示条的关闭按钮和 `?wechat=` 的未知取值没有测试；实现者记下的一个测试环境事实：RTL 的 `asyncWrapper` 在 vitest 下要配 `shouldAdvanceTime: true`，否则假定时器下 `await user.click` 会一直挂（写了理由注释）；自动化浏览器里 antd 对话框关闭后节点可能留在文档里（那个标签页的渲染帧回调不触发，动效走不到“移除”那一步）——环境现象，不是组件的缺陷

### Task 9

- **执行人**：子代理（实现者一个、评审者两个、复审者一个），控制者独立重跑前端七个命令两次、在真实应用里把三步走了一遍
- **时间**：2026-12-30 10:16 到 10:55
- **提交**：`5bcf326`（忘记密码页的三步找回流程）、`9003628`（评审后的修复轮：清旧提示、停倒计时、重进第二步时重置表单）
- **测试的命令和结果**：实现者先红后绿（红：目标文件 7 条里 6 条失败——发码没被调、掩码行和成功提示找不到、页面还是替身文案；过的那一条是保留下来的“空用户名提示必填”；绿：7 条全过）。`apps/web` 的七个命令（`format`、`format:check`、`lint`、`typecheck`、`test`、`build`、`gen:api:check`）：第一轮实现者和控制者各跑一遍，89 个文件、648 条（测试文件从 2 条到 7 条），退出码都是 0；修复轮实现者和控制者又各跑一遍，89 个文件、650 条，退出码都是 0。契约没变，`gen:api:check` 照旧是绿的
- **实现里抓到的一个真缺陷**：三步的两个 antd `Form` 在条件返回的同一树位置，React 会把第一步的 `Form` 原样复用给第二步——antd 不支持换 `form` 实例，字段还挂在旧实例上，确认密码的比对读不到新密码的值，第二步永远提交不了。实现者用最小复现排除假定时器因素后定位，给两个 `Form` 各加了稳定的 `key` 强制重挂，并把原因写进组件的注释；评审 A 核过诊断成立、修法干净
- **真实应用核对**（接口 8080 是 F-006 的 jar、前端 `pnpm dev` 在 3000）：实现者注册两个账号走了一遍（没绑定的显示“这个账号没有绑定手机号，请联系产品负责人重置”，绑定 `13900010001` 的看到掩码和倒计时，错码和弱口令各落提示条、验证码保留，改好后直接重交成功，新密码登录成功、旧密码被拒）；顺带核到绑定发码后不到 60 秒再发找回码是 `ACC_SMS_TOO_FREQUENT`（同一个手机号的 60 秒窗口跨用途）。控制者用自己的账号又走了一遍：没绑定手机号的账号和不存在的用户名是同一句；在账号安全页绑定 `13900000007` 后进第二步——“验证码将发送到 139****0007”、“55秒后可重新发送”、三个输入框；验证码填 `000000` → “验证码不正确或已过期，请重新获取”、第二步还在；正确的码配弱口令 → “这个密码太常见，请换一个”、验证码的值保留；只改密码直接重交 → “密码已重置，请用新密码登录”和指向 `/login` 的“去登录”，期间只有一次 `password-reset` 的提交、没有重发；去登录后旧密码“用户名或密码错误”停在登录页，新密码进首页。修复轮之后控制者又走了改动涉及的三处：第二步里经接口把手机号解绑、倒计时到期后点“发送验证码”——折回第一步的“这个账号没有绑定手机号，请联系产品负责人重置”，用户名还在输入框里、第二步的输入框和倒计时按钮都不在；把手机号绑回去后紧接着提交，撞上同一个手机号的 60 秒窗口——只有“发送验证码太频繁，请稍后再试”一条错误提示，旧的“没有绑定手机号”不在；等窗口过去再提交进第二步，三个输入框是空的（上一轮填的值没有回填），取码提交成功
- **评审结果**：A 路：通过——轻微 4（`noPhone` 的提示在下一次提交开始时不清理，换账号撞上限流会同时挂着两条互相矛盾的提示；提交成功进第三步时倒计时不主动清；重发为空折返第一步后再进第二步，旧表单值会回填；流程备注一条）；控制者点名的疑点都有结论：出错后倒计时照走、重交不会误调发码；用户名原样发、没有两次 trim；新密码的长度校验是按码点数算的（照 `ChangePasswordForm`），与服务端同口径。B 路：通过——WEB-U75 三条、WEB-U76 一条、WEB-U77 三条逐句有落点，验证码“保留”断的是输入框的值、重交正文里的验证码还是原值、重发的正文带着第一步的用户名，`VALIDATION_FAILED` 那条同时断言了落框下和横幅不在；轻微 2（拨 60 秒之前没有先断言按钮禁用；“没有绑定手机号”那条只断言了一个输入框不在）。一轮修复（五条轻微）后：复审通过——五条都已解决，两条新测试对旧实现有判别力（一条钉在旧提示残留上，一条钉在旧值回填上），修复改动里没有新问题
- **和计划不一致的地方及原因**：① **两个 `Form` 加 `key` 重挂**（上面那个真缺陷的修法，计划没有预见）；② **第一步的提交也走 `useFormSubmit`**（计划只写了提交骨架给第二步——实现者为了两步统一）；③ **客户端规则**：验证码 `^\d{6}$`、文案与服务端同句、`transform` 先去前后空白再校验；新密码的长度校验照 `ChangePasswordForm` 的先例加了（按码点数 8 到 64）；确认密码照 `RegisterForm` 的 `dependencies`；④ **重发的响应 `phoneMasked` 为空时回到第一步**并显示“没有绑定手机号”（计划没写这个分支）；⑤ **重发的按钮是手动管理的 `resending` 状态**（照 `PhoneSection.sendCode`），提交骨架只管两步的表单提交；⑥ 文案：两步的提交按钮都叫“提交”，成功后的链接叫“去登录”，掩码行用 `Typography.Text`
- **流程上的一处违背**：实现者第一次提交时消息文件漏了标题行，它对自己的**未推送**提交做了一次 `git commit --amend` 只改消息（硬约束写的是不 amend）。控制者核过 amend 前后两个提交的树一致（`git diff` 为空）、消息现在合规、分支上只有一个提交——保留不退；在修复简报里重申了“消息写错了也不要 amend，由控制者处理”
- **遗留的问题**：同一个手机号的 60 秒发码窗口跨用途（绑定和找回共用）——E2E-24 等待 61 秒的设计就是为它，手工验收时也要知道
