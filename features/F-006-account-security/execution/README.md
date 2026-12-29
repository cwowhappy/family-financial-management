# 执行记录

记按计划执行时每个任务的实际情况，写法见 [feature 开发](../../README.md)。

## 1. 执行总览

| 项目 | 内容 |
|---|---|
| 依据的计划版本 | v0.1 |
| 整体进度 | 已完成 2 个，共 13 个（2026-12-30 开工） |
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
