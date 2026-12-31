# 技术设计

| 项目 | 内容 |
|---|---|
| 版本 | v0.4 |
| 日期 | 2026-12-30 |
| 状态 | 已通过（2026-12-29；执行期更正随文档同步和整条分支评审的修复记入修订记录） |

只写这个 feature 范围内的设计，全局的设计引用技术文档。做法比较过的取舍记在[技术决策记录](../adr/README.md)里，正文只写做法并引用决策编号（D01 到 D16）。

设计的前提：需求规格 v0.1 已由产品负责人 2026-12-29 评审通过。四个产品规则（需求规格第 3 章第 1、3、5、6 条）产品负责人 2026-12-29 已逐个确认、都按推荐项，结论记在需求规格第 3 章补充说明；打磨项里随需求评审问的两件（F-003 遗留第 10 条、F-004 遗留第 4 条，需求第 43 条）也已确认、都按推荐项，做法见 4.5、4.6 节。

## 1. 领域模型

### 1.1 涉及的模块

| 模块 | 这次做什么 |
|---|---|
| `account` | 主体：手机号的值对象 `PhoneNumber`（新增）、验证码聚合 `VerificationCode`（新增）、`User` 聚合加绑定方法、字段加密的属性转换器、短信和微信两个网关接口与四个实现（真实 + 替身，D08）、找回密码和账号安全的应用服务、九条新接口（第 2 章）、三个迁移和一个审计约束的放宽（第 3 章）、`AuditAction` 加五个取值、清理定时任务加一类（D14） |
| `shared` | 纯 JDK 的字段加密接口 `FieldCipher`（`shared/domain`，新增）和实现 `AesGcmFieldCipher`（`shared/infrastructure`，新增包，D05）、Logback 的手机号掩码转换规则（`shared/infrastructure/logging`，新增，5.4 节）、`FieldEncryptionProperties`（`shared/application`，新增） |
| `config` | 安全相关的新装配：字段加密、短信网关、微信网关、按用户计的限流过滤器（5.2、5.6 节） |
| 其它业务模块 | 不动 |

前端：`apps/web` 改账号安全页、忘记密码页，用户菜单加“账号安全”（第 4 章），另做前面 feature 留下的两处页面改动（4.5、4.6 节）；前端加一个直接依赖 `dayjs`（D16，1.1 的版本与理由见决策 16）。构建脚本：`services/api/build.gradle.kts` 加一个运行时依赖（D09）和一条整体覆盖率规则（D13）。

### 1.2 `account`：手机号、验证码、绑定

#### 1.2.1 手机号的值对象

`PhoneNumber`（新增，`account/domain`，record，纯 JDK）。规则：

- 只收中国大陆的 11 位号码：输入去掉前后的空白后必须整体匹配 `1[3-9]\d{9}`（1 开头、第二位 3 到 9）。接口层的拦截用请求对象上的 `@NotBlank` 加 `@Pattern(regexp = "1[3-9]\\d{9}")`（照 `RegisterRequest` 的 `username` 先例，RegisterRequest.java:21-24；约束违反自动转 `VALIDATION_FAILED`、明细 `phone`，消息“请输入正确的手机号”，需求第 5 条）。仓库里没有“校验之前先 trim”的现成机制（`Username.of` 也不删空白，Username.java:18-24），前后空白的归一化放在请求 record 的 compact 构造器里做——构造时去掉前后空白、纯空白归一成 `null`（`phone == null || phone.isBlank() ? null : phone.trim()`），Bean Validation 在对象构造之后才执行，`@Pattern` 收到的已是去掉空白的形式；这样 `{}`、`""`、纯空白三种输入都只违反 `@NotBlank`、只出一条明细（切片用例的惯例是每行只违反一条校验）。`PhoneNumber.of` 对不合形式的输入抛 `IllegalArgumentException`，只作为领域内部的防线（绕过接口层的调用兜底），不承担对外的翻译。不引 `libphonenumber`（D05 的影响）。
- 规范形式是 E.164：`+86` 加 11 位（`+8613812345678`）。`value()` 返回规范形式；盲索引按它算（1.3 节）。
- `toString()` 返回掩码 `138****5678`（前 3 后 4，安全与隐私规范第 6 章第 2 条的规则；安全设计第 7 章第 1 条“敏感的内容用专门的类型承载”）。另有 `masked()` 方法给审计和接口响应用；`toString()` 与 `masked()` 同值，日志、异常消息里出现手机号时天然是掩码（照 `SessionToken.toString` 不输出令牌值的先例，SessionToken.java:64-68）。
- 工厂 `PhoneNumber.of(String raw)`，形状照 `Username.of`（Username.java:13-20）。

#### 1.2.2 `User` 聚合加绑定

`User`（account/domain/User.java:1-218）现在没有手机号、微信的字段。加五个字段和四个方法（列的 DDL 见 3.2 节）：

| 新增 | 类型 | 说明 |
|---|---|---|
| `phone` | `PhoneNumber`，可空 | 映射到 `phone_ciphertext` 列，由属性转换器加解密（1.3 节）；聚合里持有的是值对象，业务代码不接触密文（安全设计 6 章第 5 条） |
| `phoneBlindIndex` | `String`，可空 | 映射到 `phone_blind_index` 列（唯一约束），由绑定方法传入（D05：聚合不算盲索引，应用服务算好传进来） |
| `phoneBoundAt` | `Instant`，可空 | 绑定的时刻 |
| `wechatOpenid` | `String`，可空 | 明文存（需求第 39 条），唯一约束兜底 |
| `wechatBoundAt` | `Instant`，可空 | 绑定的时刻 |

| 新增方法 | 规则 |
|---|---|
| `bindPhone(PhoneNumber phone, String blindIndex, Instant now)` | 已绑定再绑抛 `PhoneAlreadyBoundException`（需求第 8 条）；写入手机号、盲索引和绑定时刻，修改时间取 `now` |
| `unbindPhone(Instant now)` | 没绑定就解绑抛 `PhoneNotBoundException`（需求第 14 条的反向）；四个手机号字段清空，不动会话（补充说明第 9 条） |
| `bindWechat(String openid, Instant now)` | 已绑定再绑抛 `WechatAlreadyBoundException`（需求第 23 条）；与绑手机号互相独立，不查手机号（补充说明第 5 条） |
| `unbindWechat(Instant now)` | 没绑定就解绑抛 `WechatNotBoundException`；清空微信两个字段 |

解绑的当前密码校验不进聚合：应用服务先用现有的 `user.matches(rawPassword, passwordHash)`（User.java:96-98）验，不对记审计失败并抛 `WrongCurrentPasswordException`（复用现有错误码 `ACC_WRONG_CURRENT_PASSWORD`，AccountErrorCode.java:29-30），通过后才调 `unbindPhone`/`unbindWechat`——和 `PasswordService.change` 的编排一致（PasswordService.java:67-81）。

绑微信和绑手机号互相独立，没有互相的前置条件（补充说明第 5 条，产品负责人 2026-12-29 确认，D04）：`bindWechat` 只判“已绑定再绑”，不查手机号，聚合里也不为前置规则留常量开关或守卫分支。

短信找回成功后清“必须先改密码”：复用现有的 `changePassword(newHash, now)`（User.java:138-143，它本来就置 `passwordChangeRequired = false`），见 1.5 节；聚合不加新方法。

#### 1.2.3 验证码聚合

`VerificationCode`（新增，`account/domain`，`@Entity`，表 `verification_codes`）。字段：标识、发起用户的标识（外键）、用途、手机号的盲索引、验证码的散列值、过期时间、已校验次数、用掉的时间、发出时间。规则都写进聚合：

- 用途是枚举 `VerificationCodePurpose`（新增）：`BIND_PHONE`（绑定手机号）、`RESET_PASSWORD`（找回密码）。列加 `CHECK`（3.2 节）。
- 只存散列：6 位数字的验证码不落库（安全与隐私规范第 2 章第 5 条“只存散列值”）。散列是 HMAC-SHA256，密钥是每行随机的盐——列里存 `code_salt`（16 字节随机数）和 `code_hash`（`HMAC-SHA256(盐, 验证码字符串)`）。6 位数字只有一百万种取值，不值得上 Argon2（D01）：HMAC-SHA256 每次微秒级，配合“5 次作废”的次数上限，离线爆破的空间被次数拦住；比较用恒定时间的 `MessageDigest.isEqual`（照注册邀请码的比较，AuthService.java:91-95）。
- 散列在事务外算好传给聚合（照口令散列的先例，“聚合只接收结果”，F-001 设计 1.2 节）：工厂 `issue(UUID id, UUID userId, VerificationCodePurpose purpose, String phoneBlindIndex, byte[] salt, byte[] codeHash, Instant now)`，过期时间 = `now + 5 分钟`（需求第 6 条；常量 `VALIDITY = Duration.ofMinutes(5)`）。
- `matches(byte[] hash)`：恒定时间比较。
- `recordFailedAttempt(Instant now)`：次数加 1，到 5 次（`MAX_ATTEMPTS = 5`，需求第 6 条）把 `consumedAt` 置为 `now`——作废，要重新获取。
- `isUsableAt(Instant now)`：没用掉、没过期。
- 发出时间就是 `created_at`；“60 秒内只能发一次”“每天最多 10 条”“每个用户每天最多 10 条”不在聚合里，靠数这张表的行（D01）：常量放聚合上（`SEND_INTERVAL = Duration.ofSeconds(60)`、`MAX_PER_PHONE_PER_DAY = 10`、`MAX_PER_USER_PER_DAY = 10`），由应用服务经仓储的计数查询核对（1.5、1.7 节）。“每天”按上海时间的自然日算，用 `shared/domain` 的 `BusinessDates`（总体架构 3.8 节：它就是“按 `Asia/Shanghai` 算今天”的公共件）。

仓储 `VerificationCodeRepository`（新增，`account/domain`）：

| 方法 | 用途 |
|---|---|
| `VerificationCode save(VerificationCode code)` | 插入 |
| `Optional<VerificationCode> findLatestUsable(String phoneBlindIndex, VerificationCodePurpose purpose, Instant now)` | 校验时取“这个手机号、这个用途”最近一条没用掉没过期的 |
| `int consumeIfUsable(UUID id, Instant now)` | 一条 `UPDATE` 把 `consumed_at` 置为 `now`，条件是没用掉且没过期；返回受影响行数（并发校验见 1.6 节） |
| `Optional<VerificationCode> findLatest(String phoneBlindIndex, VerificationCodePurpose purpose)` | 取“这个手机号、这个用途”最近一条，不看可用性：`findLatestUsable` 为空时区分“输错作废”（`attemptCount >= MAX_ATTEMPTS` → REVOKED）与“过期、重放、从没发过”（→ INVALID）（1.5 节第 3 步） |
| `int recordFailedAttempt(UUID id, Instant now)` | 一条 `UPDATE` 把次数加 1，加到 5 次（阈值取聚合的常量 `MAX_ATTEMPTS`）时同一语句把 `consumed_at` 置为 `now`——作废；`updated_at` 跟着刷新，条件是没用掉 |
| `int countSentByPhoneSince(String phoneBlindIndex, Instant since)` | 60 秒规则和每天 10 条按手机号数 |
| `int countSentByUserSince(UUID userId, Instant since)` | 每个用户每天 10 条 |
| `void deleteById(UUID id)` | 短信发送失败的补偿：删掉刚插入的验证码行（1.5 节第 4 步） |
| `int deleteExpiredBefore(Instant threshold)` | 清理（D14），返回删除行数 |

失败计数的 `recordFailedAttempt` 和验证一样，在落库事务边界之外的仓储调用里完成并独立提交（1.6 节）——输错的计数不随落库事务回滚，“错 5 次作废”才在绑定和找回两条路径上都成立。

仓储的实现 `VerificationCodeRepositoryImpl`、Spring Data 接口 `JpaVerificationCodes`（`@Modifying` JPQL 的计数与更新语句，照 `JpaSessions` 的写法，JpaSessions.java:1-58）放 `account/infrastructure/persistence`。

#### 1.2.4 微信授权状态的聚合

`WechatAuthState`（新增，`account/domain`，`@Entity`，表 `wechat_auth_states`）。字段：标识、发起用户的标识、`state` 的散列值、过期时间（发起后 10 分钟，D07）、用掉的时间、创建时间。`state` 本身不落库，只存 SHA-256（照 `SessionToken` “数据库里只存散列值”的先例，SessionToken.java:14-15 的 javadoc）；`state` 是 32 字节的安全随机数经 base64url 编码（照 `SessionToken.generate`，SessionToken.java:26-32）。方法：`isUsableAt(now)`、`consume(now)`。

仓储 `WechatAuthStateRepository`（新增，`account/domain`）：`save`、`Optional<WechatAuthState> findByStateHash(byte[] stateHash)`、`int consumeIfUsable(UUID id, Instant now)`（同 1.2.3 的单语句原子消费）、`int deleteExpiredBefore(Instant threshold)`。

### 1.3 字段加密和盲索引

接口 `FieldCipher`（新增，`shared/domain`，纯 JDK，不碰任何框架——领域层禁 `org.springframework..`，ArchitectureRules.java:94-110 的 `domainIsFreeOfFrameworks`）：

```java
/** 字段加密的端口：AES-256-GCM 的加解密和盲索引（安全设计第 6 章）。实现有状态，在基础设施层。 */
public interface FieldCipher {
  /** 明文加密成“版本:初始向量:密文”三段（各 Base64，版本是十进制数字）。 */
  String encrypt(String plaintext);
  /** 按列里存的版本选密钥解密；版本不在配置里时抛 IllegalStateException（密钥丢失或配错，是配置问题，不是数据问题）。 */
  String decrypt(String stored);   // 列值坏了（格式不对、认证失败——密文或初始向量被改、密钥不对）一律抛 FieldCryptoException（shared/domain，包装 JDK 的异常），不把 JDK 的异常类型漏给调用方
  /** 规范化之后的值的盲索引：HMAC-SHA256 的十六进制串。同一个值恒得同一个串，才能按值查找。 */
  String blindIndex(String normalized);
}
```

实现 `AesGcmFieldCipher`（新增，`shared/infrastructure`——`shared` 现在只有 api、application、domain 三个子包，共享内核的包结构见总体架构 3.8 节；`ArchitectureRules` 的 `INFRASTRUCTURE` 通配是 `ROOT + "..infrastructure.."`（ArchitectureRules.java:37），新的 `shared.infrastructure` 自动被“应用层不依赖基础设施层”“接口层不依赖基础设施层”两条规则覆盖，不需要改规则）。做法：

- AES-256-GCM，`javax.crypto`（JDK 自带，不引 Spring Security 的 crypto——应用层禁 `org.springframework.security..`（ArchitectureRules.java:126-143 的 `applicationHasNoInfrastructureDetails`），而且 Spring Security crypto 的 GCM 现成件 `AesGcmBytesEncryptor` 面向字节、不产出“版本：初始向量：密文”的列格式，盲索引它也没有现成类；JDK 的 `Cipher` 加 `GCMParameterSpec` 就够）。每次加密用 12 字节的随机初始向量、128 位认证标签；密钥和初始向量的组合不复用是 GCM 的硬要求（JDK `Cipher` 的 Javadoc），随机初始向量天然满足。
- 列格式 `版本:初始向量:密文`：版本是配置里的密钥版本号（D05），初始向量和密文各 Base64。解密按版本选密钥：版本等于当前版本用当前密钥，在 `previousKeys` 里用那把，都不在抛 `IllegalStateException`——轮换的准备做在格式和查找上，重新加密的任务不做（补充说明第 8 条）。格式不对（不是恰好三段、版本不是十进制数字、Base64 解不开）和认证失败一样抛 `FieldCryptoException`：列值只由本实现写入，读回来对不上格式就是被改过或坏了，和篡改同等对待，不返回任何近似原文；`IllegalStateException` 只留给“版本不在配置里”这一种配置问题。
- 盲索引键从主密钥派生：`blindIndexKey = HMAC-SHA256(主密钥字节, "ffm-field-blind-index-v1")`（D05），不加新的环境变量。`blindIndex` 输出十六进制（64 个字符）。
- 密钥和版本从配置读（D05）：`FieldEncryptionProperties`（新增，`shared/application`，`@ConfigurationProperties("app.security.field-encryption")` 的 record 加 `@Validated`，照 `RetentionProperties` 的写法，RetentionProperties.java:1-17）：`key`（Base64 的 32 字节；环境变量 `FIELD_ENCRYPTION_KEY` 不是属性名的宽松形式，经 application.yml 的占位符进属性，5.2 节）、`keyVersion`（`FIELD_ENCRYPTION_KEY_VERSION` 同经占位符）、`previousKeys`（`Map<Integer,String>`，M1 恒为空，为轮换留的口）。主密钥 Base64 解不开或长度不是 32 字节时构造抛 `IllegalStateException`——缺了或配错了要在启动时炸出来，不能等到第一条数据写坏（照 `RetentionProperties` javadoc 里“缺了不校验就会出事”的同一逻辑）。

属性转换器（新增，`account/infrastructure/persistence`）：

- `PhoneNumberCipherConverter implements AttributeConverter<PhoneNumber, String>`：写库 `cipher.encrypt(phone.value())`，读库 `PhoneNumber.ofE164(cipher.decrypt(列值))`（两个工厂各管一种形式：`of` 只收 11 位、`ofE164` 只收恰好 `+86` 加 11 位，互相不放宽）。转换器标 `@Converter(autoApply = true)`、实体上不写 `@Convert`——注解里引用基础设施层的类违反架构规则对领域层的约束（连注解成员也查），全库只有 `User.phone` 一个 `PhoneNumber` 属性，autoApply 等价且合规；业务代码只见值对象，加解密只发生在转换器里（安全设计 6 章第 5 条；需求第 40 条）。
- 盲索引列没有转换器：`User.phoneBlindIndex` 是普通 `String` 属性，值由应用服务算好经 `bindPhone` 传入（1.2.2 节）——它不是“密文”，是查找键，没有“对业务代码透明”的需求。
- JPA 的 `AttributeConverter` 由 Hibernate 实例化。已核实的落地（Task 1，决策 05）：Spring Boot 4.1.4 自动注册 `SpringBeanContainer`，Hibernate 7.4 的 `AttributeConverterBean` 经 `ManagedBean.getBeanInstance()` 取转换器实例，构造注入成立——转换器只留 `(FieldCipher)` 一个构造器、由容器注入；静态持有者 `PhoneColumnConverters` 没有建，装配里也没有 `configure` 调用（决策 05 的“备选”里它是试不通时的落点，没有用上）。这是仓库里第一个 JPA 转换器；验证方法是启动后让转换器实际执行一次读写（加解密往返的集成断言）。

### 1.4 网关和替身

两个网关接口放 `account/domain`，实现在 `account/infrastructure`，照 `PasswordHashGateway`、`LoginFailureGateway` 的先例（PasswordHashGateway.java:1-15、LoginFailureGateway.java:1-22；总体架构 3.5 节“网关和适配器”一行：接口在 `domain`，适配器在 `infrastructure`；3.4 节防腐层行“以后的外部服务（短信、文件存储）同理”）：

```java
/** 短信验证码的发送端口（T-21）。发送要几十到几百毫秒，调用方放在事务外面（代码规范 3.8 第 4 条）。 */
public interface SmsGateway {
  /** 给一个手机号发一条验证码短信；外部服务不可用时抛 {@link SmsDeliveryException}。 */
  void send(PhoneNumber to, String code);
}

/** 微信开放平台网站应用授权的端口（T-19 的绑定微信）。
 *  两个方法都是出网的调用，调用方放在事务外面。 */
public interface WechatGateway {
  /** 发起授权要跳转的地址（带上了回调地址和 state）。 */
  String authorizationUrl(String state);
  /** 用回调带来的 code 换用户的 openid；无效、已用过或外部服务不可用时返回 empty。 */
  Optional<String> exchangeOpenid(String code);
}
```

`SmsDeliveryException`（新增，`account/domain/exception`）不是业务规则违规，不挂错误码；应用服务捕获后抛挂 `ACC_SMS_SEND_FAILED` 的 `DomainException`（2.5 节）。`exchangeOpenid` 用 `Optional` 而不是异常：回调路径上“换不到”要转成重定向的失败提示（2.2 节），不是错误响应。

四个实现（`account/infrastructure/client`，新增包；装配与三环境的取值见 5.2、5.3 节，D08）：

| 类 | 做法 |
|---|---|
| `AliyunSmsGateway` | 用阿里云短信的 Java SDK `com.aliyun:dysmsapi20170525`（版本 5.1.0，SDK 文档）：`SendSms` 请求带 `PhoneNumbers`（E.164 兼容，SDK 文档写明允许 +/+86/0086/86 或无任何前缀）、`SignName`、`TemplateCode`、`TemplateParam`（`{"code":"123456"}`）；响应 `Code = "OK"` 算成功，其它值和超时、异常都翻成 `SmsDeliveryException`（`isv.BUSINESS_LIMIT_CONTROL` 等错误码见阿里云的错误码表）。SDK 客户端的 `endpoint` 从配置读（`app.sms.endpoint`，缺省 `https://dysmsapi.aliyuncs.com`，官方示例就是 `config.endpoint = …`）——替身不需要它，它是“真网关也可指到别处”的口子，不为此引 WireMock（D09）。SDK 的 `Config` 与 `Client` 收在 `AliyunSdkSmsSender`（实现）里，窄接口 `AliyunSmsSender` 是公开接口（测试替换的点），网关类只剩参数映射、`Code = "OK"` 判定与异常翻译 |
| `FixedSmsGateway` | 把最近发出的验证码按手机号的 E.164 存在进程内的 `ConcurrentHashMap` 里（最多 1000 个号码，满了淘汰最早的——照 `InProcessRateLimiter` 的上限思路，InProcessRateLimiter.java:21），同一个号码再发覆盖旧值。另实现一个应用层的小接口 `SentSmsCodes`（新增，`account/application`：`Optional<String> latest(String e164)`），测试专用接口（2.4 节）经它取码——接口层不依赖基础设施层（ArchitectureRules 的 `apiDoesNotDependOnInfrastructureOrConfig`），所以测试控制器只认这个接口。另带一个只给测试用的开关 `failNextSend()`：下一次 `send` 抛 `SmsDeliveryException`——集成测试经 `@Autowired` 拿到这个 bean 打开它，在接口上钉 `ACC_SMS_SEND_FAILED` 和“失败删掉刚插的验证码行”（VC-I07），不另开测试接口 |
| `WechatOpenPlatformGateway` | 不引微信的 SDK（D09 的影响），两个 HTTP 调用用 Spring 自带的 `RestClient`（`spring-boot-starter-webmvc` 已带 spring-web，build.gradle.kts:36，和 F-005 用它调汇率是同一条路）。`authorizationUrl(state)` 拼 `https://open.weixin.qq.com/connect/qrconnect?appid=…&redirect_uri=<编码后的回调地址>&response_type=code&scope=snsapi_login&state=<state>#wechat_redirect`（参数与形状照微信开放平台的官方文档）；`exchangeOpenid(code)` 调 `https://api.weixin.qq.com/sns/oauth2/access_token?appid=…&secret=…&code=…&grant_type=authorization_code`，取响应 JSON 的 `openid` 字段；`errcode` 非 0（40029 无效 code、40163 已用过，微信的错误码表）或超时返回 empty 并记 WARN。回调地址和 AppID、AppSecret 从配置读（5.2 节） |
| `FixedWechatGateway` | `authorizationUrl(state)` 返回回到本站回调的地址：`<回调地址>?code=<按 state 派生的固定测试授权码>&state=<state>`——测试授权码取 `"test-" + state`，于是每次发起授权得到不同的 code、不同的 openid（`exchangeOpenid` 对 `"test-"` 开头的 code 返回 `"wechat-test-" + code` 的 SHA-256 前 16 位十六进制，同一个 code 恒返回同一个 openid）：两个账号各发起各的授权就各绑各的微信（需求第 22 条）。集成测试里造“微信已被其它账号使用”（需求第 20 条）用账号 B 的 `state` 配账号 A 用过的 `code`——同一个 code 换两次经回调接口走不通，第二次回调时 `state` 已消费、落 `wechat=failed`；“同一个 code 换两次得到同一个 openid”的派生规则由网关的单元测试钉住。它不访问任何外部地址 |

选择哪个实现靠配置：`app.sms.provider`（`aliyun`、`fixed`）、`app.wechat.provider`（`wechat`、`fixed`），由 `config` 层按取值装配对应的 bean（`@ConditionalOnProperty`，5.2 节的表）。缺省 `fixed` 显式写进三个 profile 共用的 application.yml——`@ConditionalOnProperty` 读的是 Environment，record 字段的默认值它看不见（安全设计第 9 章“本机用假的网关，不用配置”）：`local` 不显式给就是 `fixed`；`test` 不显式给也是 `fixed`（application-test.yml 不设这两个键，主配置的缺省值兜住）；测试服务器的 `.env` 显式设 `aliyun`、`wechat`（compose 透传，照 F-005 的 `APP_EXCHANGE_PROVIDER` 那一行）；持续集成的 `.env.ci` 显式写 `fixed`（与缺省同值，为了和测试服务器的显式真实值形成对照）；生产不得运行 `test` 配置（部署架构 4.1 的口径）。

### 1.5 找回密码的流程

入口照操作流程 F-18（docs/product/用户故事与操作流程.md:1533-1556）——先输入用户名，页面告诉这个账号有没有绑定手机号（补充说明第 1 条，产品负责人 2026-12-29 确认）。

应用服务 `PasswordResetService`（现有的运维重置所在类，PasswordResetService.java:20-66）加两个公开方法；编排不加事务（口令散列要几十毫秒、短信和它的校验是出网调用，代码规范 3.8 第 4 条），事务的边界在 `UserService` 的落库方法上：

**发验证码**（`POST /api/v1/auth/password-reset/code`，公开，D02）：

1. `Username.of` 规范化用户名，`users.findByUsername` 查用户；格式不合法、用户名不存在或没绑定手机号：返回 `phoneMasked = null`，不发短信、不写验证码行——用户名不存在和没绑定是同一个响应形状（需求第 27 条，不让未登录的人试出哪些用户名存在）。
2. 用户存在且已绑定：核对配额（`countSentByPhoneSince` 60 秒 0 条、`countSentByPhoneSince` 当日 < 10、`countSentByUserSince` 当日 < 10；超了分别抛 `SmsTooFrequentException`、`SmsDailyLimitReachedException`）——注意这里的配额查询会区分“没绑定的用户名”，但那是在第 1 步已经返回 null 的分支之后，两条分支的对外响应不受影响。
3. 生成 6 位安全随机数字码（`SecureRandom`，照 `SessionService.issue` 的随机数用法，SessionService.java:26-27）；`FieldCipher.blindIndex(phone.value())` 算盲索引；生成 16 字节盐、算 HMAC 散列；`VerificationCode.issue(...)` 落库（用途 `RESET_PASSWORD`）。
4. 事务提交后调 `smsGateway.send(phone, code)`——出网在事务外（代码规范 3.8 第 4 条）；发送失败（`SmsDeliveryException`）时把刚插的验证码行删掉再抛 `ACC_SMS_SEND_FAILED`，让用户能立刻重试、不被 60 秒的间隔卡住（需求第 10 条）。删行是落库动作，事务边界照代码规范 3.8 第 1 条放在应用服务：`UserService` 加 `deleteVerificationCode(UUID id)`（`@Transactional`，内部走 1.2.3 节的 `deleteById`）；编排本身无事务，删行独立提交。
5. 响应 `{phoneMasked}`：掩码来自 `PhoneNumber.masked()`（接口层不碰领域对象，应用服务把它抄进 DTO）。

**提交重置**（`POST /api/v1/auth/password-reset`，公开，需求第 30、31 条）：

1. 新密码先过 `PasswordPolicyDomainService.validate`（PasswordPolicyDomainService.java:46-61，规则与注册一致：8 到 64 个码点、不是弱口令、不等于用户名——“不能和用户名相同”那条用请求里的 `username`）——不合规则抛现有的 `PasswordWeakException`/`PasswordEqualsUsernameException`，此时验证码未消费、不作废（需求第 30 条）。口令规则放在用户查询之前：存在与不存在的用户名对弱口令返回同一个 `ACC_PASSWORD_WEAK`，不给未登录的人留下枚举用户名的通道（需求第 27 条的精神，决策 02）。
2. `Username.of` 规范化 + `users.findByUsername` 查用户；用户不存在或没绑定：不在这里提前返回，照常走到验证码校验这一步，最后与验证码错误统一抛 `ACC_VERIFICATION_CODE_INVALID`（同一句提示，不暴露用户名是否存在、是否绑定）。
3. 用户存在且已绑定的：找验证码行（`findLatestUsable`，盲索引取自绑定手机号的盲索引——用户聚合里就有；用户不存在就没有可查的行）。没有可用的行时再查 `findLatest`：次数到上限是输错作废，抛 `ACC_VERIFICATION_CODE_REVOKED`；过期、重放、从没发过统一抛 `ACC_VERIFICATION_CODE_INVALID`（RST-I07 ②、RST-I08 ②③④ 的口径）。行可用则 `matches` 判散列；不对走“失败一次”：`recordFailedAttempt`，第 5 次时行已作废，之后抛 `VerificationCodeRevokedException`；没到 5 次抛 `VerificationCodeInvalidException`（需求第 6 条“验证码错误或过期时提示后可以重新获取”）。失败记审计（5.5 节）。集成测试钉住两条：不存在的用户名 + 弱口令也返回 `ACC_PASSWORD_WEAK`；不存在的用户名 + 合规口令返回 `ACC_VERIFICATION_CODE_INVALID`。
4. Argon2 散列新密码（`PasswordHashGateway.hash`，事务外）。
5. 单个事务里（`UserService.applySmsPasswordReset`，新增）：`consumeIfUsable` 原子消费（返回 0 行说明验证码刚被别人用掉或过期，抛 `VerificationCodeInvalidException` 整体回滚）、`user.changePassword(newHash, now)`（清 `mustChangePassword`，User.java:138-143）、`sessionService.revokeAll(userId, now)`（所有会话失效，补充说明第 9 条）、审计 `PASSWORD_RESET_BY_SMS` 成功。不自动登录、不发 Cookie（需求第 31 条）。

### 1.6 并发和事务

- **两个账号同时绑同一个手机号**：`findLatestUsable` 只取“这个号码、这个用途”最近一条可用的行（1.2.3 节）——两个账号给同一个号码各发一次码，后发的那条遮住先发的，多数交错里先发码的账号在校验这一步就失败（`ACC_VERIFICATION_CODE_INVALID`），走不到落库；乙已经提交时，甲取不到可用的行或落库撞唯一约束，后者翻成 `ACC_PHONE_TAKEN`——失败方的错误码由交错决定（BND-C01 的预期按可达分支放宽）。`phone_blind_index` 的唯一约束（3.2 节）是最后一道兜底：约束在接口上可达的窗口只有“校验已通过、落库之前，另一个账号给同一个号码发了码并先绑定成功”，黑盒测试不造这个窗口——约束本身由 BND-D01 在数据库层钉住，撞了约束之后应用服务翻译成 `PhoneTakenException` 的那一笔捕获在编排层围着落库事务（照注册并发同一用户名的既有做法：`AuthService.register` 围着事务方法捕获提交时冒出来的违例，注释写明“不在应用层按约束名甄别”的理由，原样沿用；不给共享的 `save` 加提前写出的契约），由 `UserService` 的替身（从 `applyPhoneBinding` 抛违例）在应用服务的单元用例里钉（BND-U08）。需求第 38 条的“任何时候不会出现两个账号绑着同一个手机号”由约束兜底。
- **两个账号同时绑同一个微信**：同理，`wechat_openid` 的唯一约束兜底，翻译成 `WechatTakenException`（需求第 22 条）。
- **验证码的并发校验**：同一个验证码行被两个请求同时校验（比如重复提交），`findLatestUsable` 都查得到，但消费是单条 `UPDATE … SET consumed_at = :now WHERE id = :id AND consumed_at IS NULL AND expires_at > :now`——受影响行数只有先到的那个请求是 1，后到的拿 0 行、整体回滚并提示验证码无效。计数加一同理是单条 `UPDATE`，并发下不会把次数丢掉。两次状态变更都不靠“读出来改回去”，照 `JpaSessions` 的 `@Modifying` 批量语句先例（SessionRepository.java:34-42 的注释写明了这条纪律）。
- **绑定的写路径**：`bindPhone` 的落库是 `User` 聚合的保存，单行更新，没有跨聚合的锁需求（账户、账本、家庭都不参与），不加锁。`wechat_auth_states` 的消费是单语句原子操作（1.2.4 节），回调重复到达（用户刷新）时第二次消费拿 0 行，按“没有完成绑定”重定向。
- **事务的边界**：绑定与解绑的验证在编排层事务边界之外完成并独立提交——绑定验验证码（`matches`，错则 `recordFailedAttempt`），解绑验当前口令（`matches`，错则先记审计失败再抛，照 `PasswordService.change` 的写法，PasswordService.java:73-77）。仓库的既有做法是 `@Transactional` 只写在 application 层（UserService.java:65 起）、仓储实现用 `TransactionTemplate` 包自己的写操作（UserRepositoryImpl.java:33、42-50），没有 `REQUIRES_NEW` 的先例——验证调用不进落库事务，各自提交。落库事务（`UserService.applyPhoneBinding` 等，`@Transactional`）只装“消费验证码 + 改聚合 + 审计”。这条次序是“错 5 次作废”在绑定路径成立的前提：计数若和落库同事务，输错的 `recordFailedAttempt` 会随异常一起回滚，次数永远是 0，作废就永不生效。集成测试加一条：绑定路径对同一个验证码连错 5 次，第 6 次提示验证码已作废（`ACC_VERIFICATION_CODE_REVOKED`）。短信的发送、微信的换 openid 在一切事务之外；找回密码的次序见 1.5 节（校验和散列在外、消费和落库在内）。绑定路径没有可用的行时照 1.5 节第 3 步查 `findLatest` 区分：次数到上限是输错作废（`ACC_VERIFICATION_CODE_REVOKED`），过期、重放、从没发过统一 `ACC_VERIFICATION_CODE_INVALID`（BND-I21；合并后的更正，产品负责人 2026-12-31 确认——之前一律报作废）。

### 1.7 业务规则落在哪里

| 规则 | 位置 |
|---|---|
| 大陆 11 位、第二位 3 到 9、前后空白忽略、保存 `+86`（需求第 5 条） | `PhoneNumber`（1.2.1 节）；请求对象的 `@Pattern` 先拦（compact 构造器 trim 在前），`VALIDATION_FAILED` 明细 `phone` |
| 已绑定不能再绑、没绑定不能解绑（需求第 8、13、23 条） | `User.bindPhone`/`unbindPhone`/`bindWechat`/`unbindWechat`（聚合拦） |
| 绑微信和绑手机号互相独立，没有前置条件（补充说明第 5 条，产品负责人 2026-12-29 确认） | 无前置校验：`bindWechat` 不查手机号（1.2.2 节） |
| 验证码 6 位、5 分钟、一次一用、错 5 次作废、只存散列（需求第 6 条、补充说明第 2 条） | `VerificationCode`（1.2.3 节，D01）；失败计数在落库事务外独立提交（1.6 节） |
| 同一手机号 60 秒一次、每天 10 条；每个用户每天 10 条（需求第 7 条、FS-ACC-01 异常第 7 条） | 发送入口经 `VerificationCodeRepository` 的计数查询核对（1.5 节；常量在聚合上） |
| 手机号或微信已被其它账号绑定（需求第 9、20 条） | 发送/绑定入口按盲索引或 openid 查用户（`PhoneTakenException`/`WechatTakenException`）；并发的兜底是唯一约束（1.6 节，D06） |
| 解绑要输当前密码、错误记审计（需求第 13、23 条） | 应用服务 `matches` + `WrongCurrentPasswordException`（复用现有码），审计失败一条 |
| 找回成功：密码更新、全部会话失效、`mustChangePassword` 清掉、不自动登录（需求第 31 条） | `UserService.applySmsPasswordReset`（1.5 节第 5 步） |
| 新密码不合规则验证码不作废（需求第 30 条） | 编排次序：口令规则在用户查询与消费验证码之前（1.5 节第 1、5 步） |
| 手机号加密、盲索引可查、唯一约束（需求第 34 条） | `FieldCipher`/`AesGcmFieldCipher` + 转换器（1.3 节，D05）；约束见 3.2 节（D06） |
| 完整手机号只对本人返回、别处都是掩码（需求第 36 条） | `GET /users/me` 的 `phone` 是本人；审计与日志用 `masked()`（5.4、5.5 节） |
| 解绑后不能再短信找回（FS-ACC-01 异常第 8 条） | 找回入口第 1 步“没绑定 → `phoneMasked = null`”（1.5 节） |
| 日志里手机号是掩码（需求第 37 条） | `PhoneNumber.toString()` + Logback 兜底规则（5.4 节） |
| 昵称按码点计数（需求第 44 条） | `User.register` 加码点校验（5.7 节第三件） |

### 1.8 包结构

接口服务新增（都在 `io.github.cwowhappy.familyfinance` 下）：

- `account/domain/`：`PhoneNumber`、`VerificationCode`、`VerificationCodePurpose`、`WechatAuthState`、`SmsGateway`、`WechatGateway`、`VerificationCodeRepository`、`WechatAuthStateRepository`；`exception/` 加 `VerificationCodeInvalidException`、`VerificationCodeRevokedException`、`PhoneAlreadyBoundException`、`PhoneNotBoundException`、`WechatAlreadyBoundException`、`WechatNotBoundException`、`PhoneTakenException`、`WechatTakenException`、`SmsTooFrequentException`、`SmsDailyLimitReachedException`、`SmsSendFailedException`（挂 `ACC_SMS_SEND_FAILED`）、`SmsDeliveryException`（网关异常，不挂错误码——应用服务捕获后抛上一个；照现有的先例，`account/domain/exception/` 的文件树）。
- `account/application/`：`VerificationCodeRules`（发码前的三道配额核对和验证码的散列，包内类、不是 bean——绑定手机号和找回密码两条流程共用同一套规则和同一张表的计数；整条分支评审查出两个服务里逐字重复的两份之后抽出来的，两个服务在构造器里各建一个，构造器的签名不变；新增）；`AccountSecurityService`（绑定、解绑、发绑定验证码、微信授权的编排，新增；两个清理的 purge 方法也在这里，`@Transactional`，5.8 节）、`SentSmsCodes`（测试取码的端口，新增）、`WechatProperties`（编排层拼回跳地址要读 `publicBaseUrl`，应用层不依赖基础设施；两个配置 record 的 `toString` 都是掩码）、`dto/` 加七个请求/响应对象（第 2 章）；`PasswordResetService` 加两个方法；`UserService` 加 `applySmsPasswordReset`、`applyPhoneBinding`（绑定的落库事务，1.6 节）、`deleteVerificationCode`（短信发送失败的补偿删行，1.5 节第 4 步）；`AccountMaintenanceJobs` 加一个清理方法（D14，只编排，5.8 节）；`AuditLogService` 加五个记录方法（5.5 节）。
- `account/api/`：`PasswordResetController`、`AccountSecurityController`、`TestSmsController`（新增）；`AuthController` 不动。
- `account/infrastructure/persistence/`：`PhoneNumberCipherConverter`（构造注入 `FieldCipher`，1.3 节）、`VerificationCodeRepositoryImpl`、`JpaVerificationCodes`、`WechatAuthStateRepositoryImpl`、`JpaWechatAuthStates`；`JpaUsers` 加 `findByPhoneBlindIndex`、`findByWechatOpenid`（方法名派生，JpaUsers.java:1-12 的写法）。
- `account/infrastructure/client/`：`AliyunSmsGateway`、`AliyunSmsSender`（SDK 调用的窄接口）、`AliyunSdkSmsSender`（收拢 SDK 的构造）、`FixedSmsGateway`、`WechatOpenPlatformGateway`、`FixedWechatGateway`、`SmsProperties`。
- `account/infrastructure/ratelimit/`：`AccountActionRateLimitFilter`（按用户，5.6 节）；`RateLimitProperties` 加三个字段；`RateLimitFilter` 加两条路径。
- `shared/domain/`：`FieldCipher`。
- `shared/infrastructure/`（新包）：`AesGcmFieldCipher`、`logging/MaskingMessageConverter`。
- `shared/application/`：`FieldEncryptionProperties`。
- `config/`：`FieldEncryptionConfig`、`SmsConfig`、`WechatConfig`（装配与条件注解，5.2 节）；`SecurityConfig` 的公开路径清单加四条（2.6 节）；`AccountConfig` 加按用户的限流器与过滤器。

前端新增/修改见第 4 章；构建脚本见 5.10 节。

## 2. 接口

路径与错误码照接口设计的口径：基地址 `/api/v1`（接口契约 2.1 节）；动作可以是子路径（接口设计 2.1 第 5 条）；业务规则的错误码用模块码 `ACC`（接口设计 5.3 节清单里已有），一律 422（AccountErrorCode 的类注释原文：“account 模块业务规则的错误码，一律 422”）。查重按盲索引走，`UserRepository` 加 `findByPhoneBlindIndex(String)`、`findByWechatOpenid(String)` 两个查询（1.8 节）。

### 2.1 找回密码（公开）

| 方法 | 路径 | 请求 | 响应 | 错误 |
|---|---|---|---|---|
| `POST` | `/api/v1/auth/password-reset/code` | `{ username }` | 200：`{ phoneMasked }`（字符串可空：`"138****5678"` 或 `null`） | 422：`ACC_SMS_TOO_FREQUENT`、`ACC_SMS_DAILY_LIMIT_REACHED`、`ACC_SMS_SEND_FAILED`；429：`RATE_LIMITED`（5.6 节） |
| `POST` | `/api/v1/auth/password-reset` | `{ username, code, newPassword }` | 200：`{}`（`EmptyResponse`，照退出登录的响应，EmptyResponse.java:1-4） | 422：`VALIDATION_FAILED`（`username`、`code` 的格式与必填）、`ACC_PASSWORD_WEAK`、`ACC_PASSWORD_EQUALS_USERNAME`、`ACC_VERIFICATION_CODE_INVALID`、`ACC_VERIFICATION_CODE_REVOKED`；429：`RATE_LIMITED` |

- `phoneMasked` 为空且不发短信的情形：用户名不存在、格式不合法、没绑定手机号——同一形状（需求第 27 条，D02）。
- `VALIDATION_FAILED` 明细的写法照接口设计 5.1 节（`field`/`code`/`message`）：`username` 的 `NOT_BLANK`、`code` 的 `NOT_BLANK` 与格式、`newPassword` 的 `NOT_BLANK` 与宽松上限（`@Size(max = 200)` 照 `ChangePasswordRequest`，ChangePasswordRequest.java:17）；口令规则（码点、弱口令、同名）在应用服务里验，且在用户查询之前（1.5 节，不泄露用户名是否存在）。
- `POST /auth/password-reset` 的防枚举次序：弱口令、与用户名同名这些口令规则的错误对存在与不存在的用户名一视同仁；用户名不存在时照常走到验证码校验并统一 `ACC_VERIFICATION_CODE_INVALID`（1.5 节，决策 02）。
- 两个接口都进安全设计 4.2 节的公开路径清单、`SecurityConfig` 的 `permitAll`（SecurityConfig.java:64-66 的清单扩两条）和 `SameOriginRequestFilter` 的检查范围——它们是 POST，天然在过滤器的改状态方法里（SameOriginRequestFilter.java:38-39），不用改过滤器本身；公开路径的放行在授权层，不经过过滤器的豁免清单（过滤器对一切改状态请求生效，现状如此）。
- 处在“必须先改密码”状态的已登录用户调用它们：照旧被 `PasswordChangeRequiredFilter` 拦成 403（PasswordChangeRequiredFilter.java:87-94 的放行清单只有三个接口，公开路径不豁免）——这类用户走改密码页，行为与现状一致（登录接口对这类用户的处理见 `LoginIntegrationTest` 的用例注释：不带 Cookie 的登录照样放行）。

### 2.2 账号安全（登录状态，本人）

| 方法 | 路径 | 请求 | 响应 | 错误 |
|---|---|---|---|---|
| `POST` | `/api/v1/users/me/phone/code` | `{ phone }` | 200：`{}` | 422：`VALIDATION_FAILED`（明细 `phone`：缺省或空白 `NOT_BLANK`、格式不对 `INVALID_FORMAT`）、`ACC_PHONE_ALREADY_BOUND`、`ACC_PHONE_TAKEN`、`ACC_SMS_TOO_FREQUENT`、`ACC_SMS_DAILY_LIMIT_REACHED`、`ACC_SMS_SEND_FAILED`；429：`RATE_LIMITED`（按用户，5.6 节） |
| `POST` | `/api/v1/users/me/phone` | `{ phone, code }` | 200：`UserResponse`（绑定后的当前用户，2.3 节） | 422：`VALIDATION_FAILED`（`phone` 和 `code` 都是 `@NotBlank` 加 `@Pattern`：缺省或空白 `NOT_BLANK`、格式不对 `INVALID_FORMAT`）、`ACC_VERIFICATION_CODE_INVALID`、`ACC_VERIFICATION_CODE_REVOKED`、`ACC_PHONE_ALREADY_BOUND`、`ACC_PHONE_TAKEN`；429：`RATE_LIMITED` |
| `POST` | `/api/v1/users/me/phone/unbind` | `{ currentPassword }` | 200：`UserResponse` | 422：`VALIDATION_FAILED`、`ACC_WRONG_CURRENT_PASSWORD`、`ACC_PHONE_NOT_BOUND`；429：`RATE_LIMITED` |
| `POST` | `/api/v1/users/me/wechat/authorizations` | 无正文 | 200：`{ authorizationUrl }` | 422：`ACC_WECHAT_ALREADY_BOUND`；429：`RATE_LIMITED` |
| `GET` | `/api/v1/auth/wechat/callback` | 查询参数 `code`、`state`（微信重定向带来；两个都按可缺声明 `required = false`——用户取消授权时微信回跳不带 `code`，缺了也走 `wechat=failed` 的重定向，不落成 400 或 422 的 JSON） | 302：重定向到 `«站点地址»/settings/account?wechat=bound|taken|failed` | 无响应体（失败也是重定向，不返回错误 JSON） |
| `POST` | `/api/v1/users/me/wechat/unbind` | `{ currentPassword }` | 200：`UserResponse` | 422：`VALIDATION_FAILED`、`ACC_WRONG_CURRENT_PASSWORD`、`ACC_WECHAT_NOT_BOUND`；429：`RATE_LIMITED` |

- 绑定请求带 `{ phone, code }` 而不是只带 `{ code }`：验证码行按手机号的盲索引存，校验时必须知道“验证的是哪个号码的码”——用户输错号码能当场发现（拿不到行），服务端也无状态可查“当前正在绑哪个号码”。发送和绑定两次输入同一个号码，由前端表单保持。
- 解绑不用 `DELETE` 带正文：接口设计第 4 章的方法表里 `DELETE` 的成功状态是 204、现有唯一的 `DELETE` 接口（结束会话，SessionController.java:75-93）没有正文，规范没有给“DELETE 带请求体”留位置；解绑照接口设计 2.1 第 5 条用动作子路径（`/unbind`），先例是 `POST /api/v1/families/current/dissolve`（OpenApiContractTest.java:89）。状态码用 200 加更新后的用户（调用方紧接着刷新页面数据），不用 204（D15）。
- 微信回调是服务端处理的浏览器重定向（需求第 18 条“不经过前端”）：校验 `state`（`findByStateHash` + `isUsableAt`）→ 原子消费 → `wechatGateway.exchangeOpenid(code)` → 按绑定的目标用户（来自 state 行）核对 `findByWechatOpenid` → `bindWechat` 落库并审计；任何一步失败（回跳缺 `code` 或 `state`、`state` 不一致或过期、`code` 换不到、微信已被绑、并发落库撞唯一约束）都重定向到 `wechat=failed` 或 `wechat=taken`（需求第 19、20 条），数据不变。三个取值：`bound` 成功、`taken` 微信已被其它账号使用（需求第 20 条的专用文案）、`failed` 其余一律“没有完成绑定，请重试”（需求第 19 条）。重定向的目标地址从 `app.wechat.public-base-url` 拼（5.2 节）；它是 GET，同源校验不检查（SameOriginRequestFilter.java:37-39 只查改状态方法），也进公开路径清单。
- 解绑微信解绑手机号一样要输当前密码（需求第 23 条），审计见 5.5 节；绑定与解绑都不动会话（补充说明第 9 条）。
- **绑定的范围**：绑定微信在 M1 只做绑定和解绑（D03），不用微信找回密码（规格的处理逻辑第 10、11 步和 F-18 里都没有微信这条路；产品负责人 2026-12-29 确认）。随本条给《功能规格》的更正提案见第 6 章第一张表。

### 2.3 当前用户的响应跟着变的

`UserResponse`（UserResponse.java:1-23）加三个字段，全部照“每个字段标 `requiredMode = REQUIRED`、可空的加 `nullable = true`”的现有口径（契约里不标的话前端生成的类型全是可选的）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `phone` | `String`，可空 | 本人绑定的手机号，E.164 规范形式（需求第 36 条“完整的手机号只对本人返回”；需求第 1 条“已绑定的手机号对本人显示完整的号码”）。没绑定为 `null`。`/users/me` 只返回本人，不存在“别人的手机号”出口；家庭、成员的接口不把它放进响应：成员列表是 `MembershipResponse`（MembershipResponse.java:24-33，没有 `phone` 字段），`family` 的两个服务只在内部经 `UserService.listByIds` 拿 `UserResponse` 当“按用户标识找用户名和昵称”的查找映射（FamilyService.java:203-204、MemberProfileService.java:95-104）。`listByIds` 是“看别人”的上下文：它的映射不填 `phone`（恒为 `null`，也省掉对别人手机号不必要的解密）——`UserService` 里“本人”的映射（`get`、注册登录、改密码、绑定解绑）填完整的号码，“别人”的映射（`listByIds`）不填，加一条单元用例钉住（ENC-U09）；接口上由 ENC-I01 钉住成员列表的响应没有 `phone`、没有明文。`family` 的主代码不动 |
| `phoneBoundAt` | `Instant`，可空 | 绑定的时刻 |
| `wechatBound` | `boolean` | 只给标记，不返回微信标识（需求第 21 条） |

`pnpm gen:api` 重新生成 `types.gen.ts` 后，`UserResponse`（types.gen.ts:374-380）跟着多三个键；登录、注册、改密码、绑定、解绑共用这一个响应对象，前端夹具 `aUser()`（LoginForm.test.tsx:34-44）补缺省值。

### 2.4 测试专用的接口（只在替身下装配）

| 方法 | 路径 | 请求 | 响应 | 说明 |
|---|---|---|---|---|
| `GET` | `/api/v1/test/sms/latest-code` | 查询参数 `phone`（E.164 或 11 位，服务端规范化） | 200：`{ code }`（最近一条验证码，6 位数字） | 要登录（不在公开清单里）；只在 `app.sms.provider=fixed` 时存在 |

- 路径前缀沿用测试接口现有的 `/api/v1/test`（TestControllers.java:27 的 `@RequestMapping`），但它是主代码里真实的接口、不是 `@Hidden` 的测试夹具：替身网关装配时它就在生产代码里，端到端要靠它取码（需求补充说明第 11 条）。装配用 `@ConditionalOnProperty(name = "app.sms.provider", havingValue = "fixed")`（照 F-005 对网关实现的条件装配方式）——`aliyun` 装配时这个控制器类不注册，路径 404，真实环境暴露不了验证码。
- 它依赖应用层接口 `SentSmsCodes`（1.4 节），不碰基础设施层（架构规则）。
- 接口契约和契约测试的清单里要有它（任务说明定的）：`OpenApiContractTest.FEATURE_ENDPOINTS`（现在 54 条）加这一条；该测试第 161 行的断言“`paths` 里不得有 `/api/v1/test/` 开头的路径”（防 `TestControllers` 混进契约）要改成豁免这一条精确路径——`noneMatch(path -> path.startsWith("/api/v1/test/") && !path.equals(TestSmsController.PATH))`，`TestControllers` 的 `@Hidden` 挡其余的照旧有效。
- 契约测试是 `@IntegrationTest`，经 `@ActiveProfiles("test")`（support/IntegrationTest.java:23）跑 `test` 配置；`fixed` 的缺省在三个 profile 共用的 application.yml（5.2 节），`test` 不显式给落到 `fixed`，所以导出的 `openapi.json` 里这条路径恒存在；若有人把 `test` 下的 provider 显式改成 `aliyun`，这条断言会失败——这是有意为之的提醒，不是缺陷。

### 2.5 业务规则的错误码

`AccountErrorCode`（AccountErrorCode.java:10-45，现有 8 个取值）加 11 个（新增，全部 422；`ACC_WRONG_CURRENT_PASSWORD` 复用现有的，不新增）：

| 取值 | 对应规格的异常与边界 | 复用情况 |
|---|---|---|
| `ACC_VERIFICATION_CODE_INVALID` | 验证码错误或已过期（FS-ACC-01 异常第 6 条） | 新增 |
| `ACC_VERIFICATION_CODE_REVOKED` | 同一验证码输错 5 次已作废，要重新获取（需求第 6 条） | 新增 |
| `ACC_PHONE_ALREADY_BOUND` | 已绑定手机号的账号再绑（需求第 8 条） | 新增 |
| `ACC_WECHAT_ALREADY_BOUND` | 已绑定微信的账号再绑（需求第 23 条） | 新增 |
| `ACC_PHONE_NOT_BOUND` | 没绑定就解绑（需求第 13 条的反向） | 新增 |
| `ACC_WECHAT_NOT_BOUND` | 没绑定微信就解绑 | 新增 |
| `ACC_PHONE_TAKEN` | 手机号已被其它账号绑定（FS-ACC-01 异常第 9 条、需求第 9 条） | 新增 |
| `ACC_WECHAT_TAKEN` | 微信已被其它账号绑定（需求第 20 条） | 新增 |
| `ACC_SMS_TOO_FREQUENT` | 60 秒内重复发送（FS-ACC-01 异常第 7 条） | 新增 |
| `ACC_SMS_DAILY_LIMIT_REACHED` | 当天的条数用完（需求第 7 条） | 新增 |
| `ACC_SMS_SEND_FAILED` | 短信没有发出去（需求第 10 条，提示“验证码发送失败，请稍后重试”） | 新增 |

- 手机号格式不对不设业务码：请求对象上的 `@Pattern` 拦下后走参数校验 `VALIDATION_FAILED`（422）、明细 `{ "field": "phone", "code": "INVALID_FORMAT", "message": "请输入正确的手机号" }`（接口设计 5.1 节的明细码口径；前后空白的 trim 在进校验前由请求 record 的 compact 构造器做，1.2.1 节）。
- 用户名不存在不设业务码：和没绑定手机号同一个响应（`phoneMasked = null`，需求第 27 条）。
- 发送太频繁、条数用完也可以做成 429——它们有数值语义，但它们是业务配额而不是接口层的请求限流，按“业务规则的错误码”处理更贴接口设计 5.3 节的定义；接口层的 429 只留给 5.6 节的两个限流器。
- 每个码对应一个领域异常类（1.8 节的清单），照现有“一个错误码一个异常”的先例（AccountErrorCode 的 8 个码对 7 个异常类，`ACC_PASSWORD_CHANGE_REQUIRED` 由过滤器直接写响应，无异常类）。

### 2.6 认证、公开路径、限流

| 接口 | 谁可以调 | 未登录 | 必须先改密码 | 跨站（`SameOriginRequestFilter`） | 限流 |
|---|---|---|---|---|---|
| `POST /auth/password-reset/code`、`POST /auth/password-reset` | 公开 | 放行 | 已登录的这类用户 403（2.1 节） | POST，受检；跨站 403 `FORBIDDEN` | 每个客户端地址每分钟 10 次，两条路径各一个限流器，429 + `Retry-After`（5.6 节） |
| `GET /auth/wechat/callback` | 公开 | 放行（绑定动作在 state 行上，不靠会话） | 已登录的这类用户 403（GET 不在放行清单；这类用户先用改密码页） | GET，不受检 | 不设（一次性 state + 10 分钟过期封住刷的收益，D07） |
| `POST /users/me/phone/code`、`/phone`、`/phone/unbind`、`/wechat/authorizations`、`/wechat/unbind` | 本人（登录） | 401 `UNAUTHORIZED` | 403 `ACC_PASSWORD_CHANGE_REQUIRED` | POST，受检；跨站 403 | 每个用户每分钟 10 次（一个限流器管五条路径，5.6 节） |
| `GET /users/me` | 本人 | 401 | 放行（现有三个豁免之一，PasswordChangeRequiredFilter.java:34） | GET，不受检 | 不限流（现状） |
| `GET /test/sms/latest-code` | 登录用户，且只在替身装配下存在 | 401 | 403 | GET，不受检 | 不设（测试专用） |

`SecurityConfig` 的 `permitAll` 清单（SecurityConfig.java:64-66）加三条：`/api/v1/auth/password-reset/code`、`/api/v1/auth/password-reset`、`/api/v1/auth/wechat/callback`；常量放在对应控制器上（照 `AuthController.PATH_REGISTER` 的写法，AuthController.java:33）。

## 3. 数据

### 3.1 迁移文件

现有迁移到 `V0020`（F-005 已合并，`V0016` 到 `V0020` 是它的五个）。本 feature 的迁移从 `V0021` 起接着排（数据库规范 5.2：序号一直递增，不重复）。已合并的迁移不改，只追加这四个（数据库规范 5.3、5.4：一个迁移一件事，文件开头的注释写明属于 F-006）：

| 文件 | 做什么 |
|---|---|
| `V0021__add_phone_and_wechat_to_users.sql` | `users` 加 5 列和 2 个唯一约束（3.2 节） |
| `V0022__create_verification_codes.sql` | 建 `verification_codes`（3.2 节） |
| `V0023__widen_audit_actions_for_account_security.sql` | 放宽 `ck_audit_logs_action`：删掉旧约束、按 F-005 合并后的 11 个取值（它的 `V0020` 加了 `LEDGER_SETTINGS_CHANGED`）加本 feature 的 5 个重建同名约束，共 16 个（照 `V0015` 的写法，V0015__widen_audit_actions.sql:1-7） |
| `V0024__create_wechat_auth_states.sql` | 建 `wechat_auth_states`（3.2 节） |

### 3.2 各表

**`users` 的新列**（`V0021`；命名照数据库规范第 2 章，可空因为绑定可选）：

```sql
ALTER TABLE users ADD COLUMN phone_ciphertext  text;
ALTER TABLE users ADD COLUMN phone_blind_index text;
ALTER TABLE users ADD COLUMN phone_bound_at    timestamptz;
ALTER TABLE users ADD COLUMN wechat_openid     text;
ALTER TABLE users ADD COLUMN wechat_bound_at   timestamptz;

ALTER TABLE users ADD CONSTRAINT ux_users_phone_blind_index UNIQUE (phone_blind_index);
ALTER TABLE users ADD CONSTRAINT ux_users_wechat_openid     UNIQUE (wechat_openid);
```

- 唯一约束建在 `phone_blind_index` 上，不在密文列上（D06）：密文带随机初始向量，同一个号码两次加密的列值不同，唯一约束会误拦“解绑后再绑同一个号”；盲索引对规范形式恒等（HMAC），查重（`findByPhoneBlindIndex`）和约束用的是同一个值。规格 2.1 节“手机号、微信标识各自全局唯一”落在这一列上。PostgreSQL 的唯一约束不拦 NULL，多行没绑定的用户互不干扰。
- “规范化”在文档里的说法：安全设计 6 章第 4 条“对规范化之后的值算 HMAC-SHA256”的规范化就是 E.164（`+86` 加 11 位，`PhoneNumber.value()`），随第 6 章的文档同步写明（第 6 章第一张表）。
- `wechat_openid` 明文存、加唯一约束（需求第 39 条）。

**`verification_codes`**（`V0022`；列与 1.2.3 节的聚合一一对应）：

```sql
CREATE TABLE verification_codes (
    id                uuid         PRIMARY KEY,
    user_id           uuid         NOT NULL,
    purpose           text         NOT NULL,
    phone_blind_index text         NOT NULL,
    code_salt         bytea        NOT NULL,
    code_hash         bytea        NOT NULL,
    attempt_count     integer      NOT NULL,
    expires_at        timestamptz  NOT NULL,
    consumed_at       timestamptz,
    created_at        timestamptz  NOT NULL,
    updated_at        timestamptz  NOT NULL,
    CONSTRAINT fk_verification_codes_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_verification_codes_purpose CHECK (purpose IN ('BIND_PHONE', 'RESET_PASSWORD')),
    CONSTRAINT ck_verification_codes_attempt_count CHECK (attempt_count >= 0)
);

-- 发码的配额按“盲索引 + 发出时间”数；校验取最近一条可用的
CREATE INDEX ix_verification_codes_phone_blind_index ON verification_codes (phone_blind_index, created_at);
-- 每个用户每天 10 条按发起人数
CREATE INDEX ix_verification_codes_user_id ON verification_codes (user_id);
-- 清理按过期时间删（D14）
CREATE INDEX ix_verification_codes_expires_at ON verification_codes (expires_at);
```

- 不存验证码的明文、不存手机号本身（只有盲索引）：这张表丢了也推不出任何号码（安全与隐私规范第 2 章第 5 条、D01）。
- `attempt_count` 不加“不大于 5”的上限 `CHECK`：第 5 次失败由聚合把行作废，超过 5 的值只会出现在并发加一竞争的瞬间，约束拦不住也拦不对（并发语义靠 1.6 节的单语句更新）。

**`wechat_auth_states`**（`V0024`）：

```sql
CREATE TABLE wechat_auth_states (
    id          uuid         PRIMARY KEY,
    user_id     uuid         NOT NULL,
    state_hash  bytea        NOT NULL,
    expires_at  timestamptz  NOT NULL,
    consumed_at timestamptz,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT fk_wechat_auth_states_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ux_wechat_auth_states_state_hash UNIQUE (state_hash)
);

CREATE INDEX ix_wechat_auth_states_expires_at ON wechat_auth_states (expires_at);
-- 外键的列要有覆盖它的索引（数据库规范 6.1 第 1 条；写死清单测试的 foreignKeyColumnsAreIndexed 会查）
CREATE INDEX ix_wechat_auth_states_user_id ON wechat_auth_states (user_id);
```

`state` 的存法是库里的一行（D07）：行带发起用户的标识，回调时凭散列找行、原子消费，10 分钟过期由清理任务收尾。

### 3.3 期望值的 CSV 和写死清单要改的地方

- `expected-columns.csv`（services/api/src/test/resources/schema/expected-columns.csv:6-15 是 users 现有 10 行）：`users` 加 5 行（`phone_ciphertext,text,YES`、`phone_blind_index,text,YES`、`phone_bound_at,timestamptz,YES`、`wechat_openid,text,YES`、`wechat_bound_at,timestamptz,YES`）；新增 `verification_codes` 的 11 行、`wechat_auth_states` 的 7 行（第 3 列 `NO`/`YES` 按上面的 DDL）。
- `expected-indexes.csv`（同文件 :12-20 是三张表现有的 9 行）：`users` 加 `ux_users_phone_blind_index`、`ux_users_wechat_openid`；`verification_codes` 加 `verification_codes_pkey` 和 3 个 `ix_`；`wechat_auth_states` 加 `wechat_auth_states_pkey`、`ux_wechat_auth_states_state_hash`、`ix_wechat_auth_states_expires_at`、`ix_wechat_auth_states_user_id`（外键列的索引，数据库规范 6.1 第 1 条）。
- `SchemaMatchesDesignMigrationTest`：`BUSINESS_TABLES` 从 18 张加到 20 张（`verification_codes`、`wechat_auth_states` 按迁移次序插在 `audit_logs` 之后）；`EXPECTED_FOREIGN_KEYS` 加 `fk_verification_codes_user_id`、`fk_wechat_auth_states_user_id`。
- `AuditActionsMigrationTest.LEGAL_ACTIONS`（AuditActionsMigrationTest.java:35-48）：现有 11 个取值（`account/domain/AuditAction.java`），加本 feature 的 5 个动作、总数断言 11 改 16，用例名、javadoc 和 `@DisplayName` 里的“十一个”一起改成反映新数量（十六个）的说法（照 V0015、V0020 放宽时该测试跟着改的先例）。
- `OpenApiContractTest.FEATURE_ENDPOINTS`（现在 54 条）加 9 条：找回密码两条、绑定与解绑手机号三条、发起授权一条、微信回调一条、解绑微信一条、测试取码一条，变 63 条；`@DisplayName` 里的总数和 `noneMatch` 的豁免见 2.4 节。接口变了先 `./gradlew exportOpenApi` 重新导出 `openapi.json`，前端 `pnpm gen:api` 重新生成类型（build.gradle.kts:135-141 的任务定义，CLAUDE.md:50 的流程）。
- `AuditActionsMigrationTest.newUser()` 直接插 `users` 行的 SQL（AuditActionsMigrationTest.java:77-91）不含新列，可空列不影响——不用改。

## 4. 页面与交互

### 4.1 路由与导航

| 路由 | 内容 | 登录 |
|---|---|---|
| `/settings/account` | 账号安全页（现有页面改造，见 4.2） | 要登录。服务端组件取 `GET /users/me`（`requireUser`，lib/auth.ts:44-79），表单是客户端组件 |
| `/forgot-password` | 忘记密码页（现有页面改造，见 4.3） | 公开（`apps/web/src/app` 的 `(public)` 组） |

用户菜单加“账号安全”：`UserMenu` 的菜单项现在是“设置”（指向 `/settings/account`）和“退出登录”（UserMenu.tsx:36-42）——把“设置”一项的名字改成“账号安全”，地址不变。现有的“设置”导航就是这个账号安全页：顶部导航的“设置”项（AppShell.tsx:24，指向同一页）保留不动，不另加导航项，也不在用户菜单里再加一个入口。页面顶部标题已经是“账号安全”（`AccountSettingsHeading` 渲染的文案与页面的 metadata 都是它，AccountSettingsHeading.tsx:11、settings/account/page.tsx:8-10，无需改），需求第 1 条“用户菜单里有‘账号安全’”即满足。

### 4.2 账号安全页

现状：页面里是改密码表单（`ChangePasswordSection` 内嵌 `ChangePasswordForm`）和会话列表。改成三段：

- **手机号**：未绑定时显示“未绑定”和一个“绑定”操作——点开后是三步表单（输入手机号 → “发送验证码”按钮，发出后 60 秒倒计时（需求第 7 条，按钮暂时不能点）→ 输入验证码 → “绑定”）；已绑定时显示完整号码和“解绑”按钮（需求第 1 条）：接口返回的是 E.164，页面上显示时去掉 `+86`（`13900000001`，国内号码不带国家码更好认；一个纯函数处理，别的国家码原样显示）。错误按错误码落位：`VALIDATION_FAILED` 的 `phone` 明细落到输入框下（照 `applyApiErrorToForm` 的 FIELDS 白名单机制，`FIELDS` 常量在 ChangePasswordForm.tsx:13、调用在 64 行），`ACC_SMS_TOO_FREQUENT`/`ACC_SMS_DAILY_LIMIT_REACHED`/`ACC_SMS_SEND_FAILED`/`ACC_VERIFICATION_CODE_*`/`ACC_PHONE_TAKEN`/`ACC_PHONE_ALREADY_BOUND` 显示在表单上方的提示条（照 `ApiError.message` 直接展示的口径，LoginForm.test.tsx:72-88 的同款断言）。
- **微信**：未绑定时“绑定微信”按钮——点击调 `POST /users/me/wechat/authorizations`，拿到 `authorizationUrl` 后调 `window.location.assign(authorizationUrl)` 跳过去（组件测试替换这个方法来断言，jsdom 不实现导航）（真实环境是微信的扫码页，替身环境直接回到本站回调，5.3 节）；已绑定时显示“已绑定”和“解绑”（需求第 1、21 条：不显示任何微信标识）。
- **修改密码**：现有内嵌表单换成一条指向 `/change-password` 的入口（链接卡片，需求第 3 条“指向 F-001 已有的改密码页，不再做一份”）；`ChangePasswordSection` 组件随之移除，`ChangePasswordForm` 保留（改密码页还在用）。会话列表不动。
- **解绑的表单**：手机号和微信的“解绑”都弹一个对话框（antd `Modal` + `Form`），输入当前密码后提交（需求第 13、23 条）；密码错误时 `ACC_WRONG_CURRENT_PASSWORD` 的说明落在密码输入框下。成功后 `router.refresh()`，页面数据换成解绑后的 `/users/me`。
- 页面按 `?wechat=bound|taken|failed` 查询参数提示（5.3 节回调重定向的目标）：`bound` 显示“微信已绑定”、`taken` 显示“这个微信已被其它账号使用”、`failed` 显示“没有完成绑定，请重试”（需求第 19、20 条）。提示条是账号安全页的服务端组件渲染的一个小的客户端组件——`useSearchParams` 是客户端钩子，服务端组件拿不到；它读参数显示对应文案，随后 `router.replace` 把参数从地址里清掉，刷新不重复弹（不另建回调页）。

### 4.3 忘记密码页

`ForgotPasswordForm`（apps/web/src/features/auth/components/ForgotPasswordForm.tsx，现在只有一句“联系产品负责人重置”的替身文案）改成三步（D02）：

1. **输入用户名**，提交调 `POST /api/v1/auth/password-reset/code`。
2. 响应 `phoneMasked` 非空：显示掩码号码（如“验证码将发送到 138****5678”）和“发送验证码”（已在第 1 步发过第一条，按钮进入 60 秒倒计时，可重发）；下方是验证码输入框和新密码（含确认密码，照注册表单的两次输入写法）；提交调 `POST /api/v1/auth/password-reset`。响应 `phoneMasked` 为空：显示“这个账号没有绑定手机号，请联系产品负责人重置”（需求第 26 条；用户名不存在的也是这一句，需求第 27 条）——现有的替身文案删掉。
3. 成功后显示“密码已重置，请用新密码登录”和去登录的链接（需求第 31 条，不自动登录）；验证码错误或过期（`ACC_VERIFICATION_CODE_INVALID`/`ACC_VERIFICATION_CODE_REVOKED`）提示后可以重新获取，手机号不用重填（需求第 6 条）；新密码不合规则（`ACC_PASSWORD_WEAK` 等）改好再提交，验证码还在有效期内不作废（需求第 30 条）。

登录页的“忘记密码”入口不动（`LoginForm` 已有链接）。页面在 `(public)` 组，布局照旧；客户端组件直接调 `features/auth/api.ts` 新增的两个函数（照现有 `login`/`register` 的封装写法）。

### 4.4 数据怎么取

- 账号安全页的服务端组件调 `requireUser()` 拿 `/users/me`（登录与改密码的跳转逻辑都是现成的，lib/auth.ts:44-79），把 `user` 传给手机号、微信和 `?wechat=` 提示条三个客户端组件；绑定、解绑成功后 `router.refresh()` 让服务端重新取。
- 忘记密码页是客户端组件，不需要登录态；三个状态（输用户名、输验证码和密码、完成提示）用组件内的 `useState`，不引入路由状态。
- 类型全部来自 `pnpm gen:api` 生成的 `types.gen.ts`（照代码规范 4.5 第 3 条的口径，F-005 设计 4.10 节同款声明）；新增的请求/响应类型（`phoneMasked`、`authorizationUrl`、`code` 等）不手写。

### 4.5 流水页筛选栏的日期控件（F-003 遗留第 10 条）

现状核过：筛选栏是客户端组件 `TransactionFilters`（features/transactions/components/TransactionFilters.tsx，文件头已有 `"use client"`——被服务端页面 `app/(app)/transactions/page.tsx` 直接引用又用了 antd，这条边界照 F-003 计划第 1 节和 F-004 计划第 1 节的教训核对过，无需新加），开始、结束日期是两个手输 `Input`（值是 `YYYY-MM-DD` 字符串，格式靠表单里的 `DATE_PATTERN` 规则拦）。按 D16 换成 antd 的 `DatePicker`（值是 dayjs）：

- **控件值与地址栏参数的对应**：页面服务端按现有 `readSearch`（features/transactions/search-params.ts）读出的 `from`、`to`（`YYYY-MM-DD`）转成 dayjs 作为控件初始值；选了日期点“查询”时，表单提交把 dayjs 值格式化回 `YYYY-MM-DD` 写进 `TransactionSearch`，`toHref` 照旧写 `from`、`to`，服务端照旧 `readSearch`、`toApiQuery`。地址栏参数和接口查询串都不变（仍是 `YYYY-MM-DD`；`readSearch` 对只该有一个值的取第一个，`lib/query-params.ts` 的公共读法不动）。
- **清空**：控件的值是 null 时提交按该字段没选处理；两个日期都清空又没勾“全部日期”时视同勾了（F-003 决策 17 的现有提交逻辑不变，地址写 `range=all`、不带 `from`、`to`）。
- **“本月”的默认范围照旧由服务端页面补**（地址没带 `from`、`to`、`range` 时 `readSearch` 补本月、`defaultDates` 为真不写进地址）；带着 `from`、`to` 进来时控件显示那两天。
- **格式不对的参数照现有口径处理**：`readSearch` 不做格式校验、原样交给接口查询串（现有行为，不动）；控件把解析不出日期的参数值按空处理（显示为空、提交按没选）。手输格式不对的 `DATE_PATTERN` 两条表单校验随文本框删除——控件选不出格式不对的值。
- `dayjs` 提为前端的直接依赖（D16）：`apps/web/package.json` 写 `"dayjs": "1.11.23"`——与 antd 6.7.5 传递依赖解析出的版本一致（锁文件现值 1.11.23；pnpm 的隔离下页面代码本就 import 不到传递依赖，直接用它构造和格式化控件的值就要显式声明）；`pnpm install` 后锁文件跟着变。

### 4.6 流水详情页对“不在当前账本或不存在”走 404（F-004 遗留第 4 条）

现状核过：详情页是服务端组件（`app/(app)/transactions/[transactionId]/page.tsx` 的 `TransactionDetailPage`），取这一笔走 `serverRequest`（lib/server-request.ts）→ `sendRequest`（lib/api-client.ts，状态码不在 200 到 299 抛 `ApiError`）；页面不接这个错误，落到 `src/app/error.tsx` 的根级错误边界（“页面没有加载出来”），仓库里还没有 `not-found.tsx`。改成：页面把“取这一笔”这一个请求的失败接住——“不在当前账本”与“不存在”（含已删除的流水）两种响应接口返回的是同一份 404 + `NOT_FOUND`（F-002 起的口径，status 不动），前端按 `ApiError` 的 `code` 判——都调 Next 的 `notFound()`，渲染 Next 缺省的 404 页，不再落进错误边界；不另建自定义 `not-found.tsx`。并行的账户、分类、成员档案请求和其余错误（网络、超时、别的状态码）照旧交给错误边界。

## 5. 横切的技术事项

### 5.1 出网的客户端

- **短信**：`AliyunSmsGateway` 持有一个 SDK 的 `Client`（构造时用 `com.aliyun.teaopenapi.models.Config` 设 `accessKeyId`、`accessKeySecret`、`endpoint`——三个都从 `SmsProperties` 读，形状照 SDK 的官方示例）；`send` 调 `client.sendSms(...)`，同步调用（SDK 文档只列了同步的用法）。单次调用，没有批量（`SendBatchSms` 用不上）。
- **微信**：`WechatOpenPlatformGateway` 用 `RestClient`（连接超时 3 秒、读取超时 5 秒，`RestClient.Builder` 在 `WechatConfig` 里建——比 F-005 汇率的 10 秒读超时短，扫码回调的等待方是人）：`authorizationUrl` 是纯字符串拼接不出网；`exchangeOpenid` 出网一次。
- 两个网关的调用都不在事务里（代码规范 3.8 第 4 条）：发码的次序见 1.5 节第 4 步（先落库后发送，失败删行），回调的次序见 2.2 节（先消费 state 再换 openid）。超时、失败、重试的口径照 F-005 设计 5.5 节：失败记 WARN（带异常对象）、靠用户重试或下一轮，不做进程内重试；短信发送失败删掉刚插的验证码行是唯一的补偿动作（1.5 节第 4 步）。

### 5.2 配置和三个环境的差异

新配置键（`@ConfigurationProperties` record + `config` 里的 `@EnableConfigurationProperties`，照 `AccountConfig` 的写法，AccountConfig.java:30）：“默认值”一列的键和值显式写进三个 profile 共用的 application.yml——`@ConditionalOnProperty` 读的是 Environment，record 字段的默认值它看不见，替身的缺省必须落在配置文件里（1.4 节）：

| 配置键 | 环境变量 | 默认值（写进 application.yml） | local | test（compose 测试栈，持续集成与本机端到端） | 测试服务器（compose + 服务器的 .env） | 生产 |
|---|---|---|---|---|---|---|
| `app.security.field-encryption.key` | `FIELD_ENCRYPTION_KEY`（经占位符）；集成测试经 `IntegrationTest` 的 `@TestPropertySource` 给一个公开的测试值（照 `app.registration.invite-code=test-invite` 的先例，IntegrationTest.java:28） | `${FIELD_ENCRYPTION_KEY:}`（空缺省） | application-local.yml 覆盖为只用于本机的公开假值（`MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=`，32 字节的 Base64，性质同 `local-dev-invite-code`） | application-test.yml 覆盖为 `${FIELD_ENCRYPTION_KEY}`（无默认值，缺了启动报错——需求第 35 条照注册邀请码的先例） | 由 `.env.ci` / 服务器 `.env` 提供（compose 透传） | 上线时另定；不得运行 `test` 配置 |
| `app.security.field-encryption.key-version` | `FIELD_ENCRYPTION_KEY_VERSION`（经占位符） | `${FIELD_ENCRYPTION_KEY_VERSION:1}` | 缺省 | 缺省或显式 `1` | 显式 `1` | 上线时另定；不得运行 `test` 配置 |
| `app.security.field-encryption.previous-keys` | — | 空 | 不配 | 不配（M1 单密钥） | 不配 | 上线时另定；不得运行 `test` 配置 |
| `app.sms.provider` | `APP_SMS_PROVIDER`（宽松绑定） | `fixed` | 缺省 `fixed` | `.env.ci` 显式 `fixed`（与缺省同值，为了清楚） | 服务器 `.env` 显式 `aliyun` | 上线时另定；不得运行 `test` 配置 |
| `app.sms.endpoint` | `APP_SMS_ENDPOINT`（宽松绑定） | `https://dysmsapi.aliyuncs.com` | 不配（fixed 不用） | 不配 | 缺省（D09 的口子） | 上线时另定；不得运行 `test` 配置 |
| `app.sms.access-key-id` / `app.sms.access-key-secret` | `ALIYUN_SMS_ACCESS_KEY_ID` / `ALIYUN_SMS_ACCESS_KEY_SECRET`（经占位符） | `${ALIYUN_SMS_ACCESS_KEY_ID:}` / `${ALIYUN_SMS_ACCESS_KEY_SECRET:}`（空缺省——占位符解析不到会让上下文起不来，缺省不能省） | 不配（fixed 不装配，真实网关的 bean 根本没创建） | 不配（同左） | 服务器 `.env`（RAM 用户只授权短信，T-21） | 上线时另定；不得运行 `test` 配置 |
| `app.sms.sign-name` / `app.sms.template-code` | `APP_SMS_SIGN_NAME` / `APP_SMS_TEMPLATE_CODE`（宽松绑定） | 无 | 不配 | 不配 | 服务器 `.env`（平台赠送的签名和标准模板，T-21） | 上线时另定；不得运行 `test` 配置 |
| `app.wechat.provider` | `APP_WECHAT_PROVIDER`（宽松绑定） | `fixed` | 缺省 `fixed` | `.env.ci` 显式 `fixed` | 服务器 `.env` 显式 `wechat` | 上线时另定；不得运行 `test` 配置 |
| `app.wechat.app-id` / `app.wechat.app-secret` | `WECHAT_APP_ID` / `WECHAT_APP_SECRET`（经占位符） | `${WECHAT_APP_ID:}` / `${WECHAT_APP_SECRET:}`（空缺省） | 不配（fixed 不用） | 不配 | 服务器 `.env` | 上线时另定；不得运行 `test` 配置 |
| `app.wechat.public-base-url` | `APP_WECHAT_PUBLIC_BASE_URL`（宽松绑定） | `http://localhost:3000` | 缺省（本机前端地址） | `.env.ci` 设 `http://localhost:8088`（整套环境的入口） | 服务器 `.env`（`http://<IP>` 或备案后的域名，用于 redirect_uri 和绑定后的回跳） | 上线时另定；不得运行 `test` 配置 |

键名说明：环境变量能否直接绑定看它和属性全名是否一一对应——点与连字符都换下划线、整体大写（`APP_SMS_PROVIDER` ↔ `app.sms.provider`，照 `APP_SECURITY_RATE_LIMIT_*` 的既有先例，compose.yaml:68-74）；表里标“宽松绑定”的键走这条路。`ALIYUN_SMS_ACCESS_KEY_ID/SECRET`、`WECHAT_APP_ID/SECRET`、`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION` 不是任何属性名的宽松形式（`FIELD_ENCRYPTION_KEY` 对应不到 `app.security.field-encryption.key`，那要 `APP_SECURITY_FIELD_ENCRYPTION_KEY`），经 application.yml 的占位符进属性：`app.sms.access-key-id: ${ALIYUN_SMS_ACCESS_KEY_ID:}` 这样（照 application.yml:76 `invite-code: ${REGISTRATION_INVITE_CODE:…}` 的先例；占位符必须带缺省，否则环境变量没设时解析失败、上下文起不来）。`FIELD_ENCRYPTION_*` 是安全设计第 9 章已定的名字，不动；阿里云的 AccessKey 不用 SDK 默认的 `ALIBABA_CLOUD_ACCESS_KEY_*`：那两个名字是阿里云全家桶共用的全局变量，配了它别的阿里云工具也会捡走，和“一个环境一套、不共用”的密钥原则（安全设计第 9 章）不合；微信用 `WECHAT_APP_ID`/`WECHAT_APP_SECRET`（部署侧习惯的名字，安全设计第 9 章表里就叫“微信开放平台的 AppID 和 AppSecret”）。

三个新限流阈值同样显式写进 application.yml，默认都是 10：`app.security.rate-limit.password-reset-code-per-minute`、`app.security.rate-limit.password-reset-submit-per-minute`、`app.security.rate-limit.account-action-per-minute`（键名照现有三个键的写法，application.yml:94-99；环境变量 `APP_SECURITY_RATE_LIMIT_PASSWORD_RESET_CODE_PER_MINUTE` 等与属性全名对应，走宽松绑定，不用占位符）。

装配（`config/` 新增三个配置类，都 `@ConditionalOnProperty` 选实现，D08）：`FieldEncryptionConfig` 建 `AesGcmFieldCipher` bean（1.3 节；转换器由 Spring 的 `BeanContainer` 注入，没有 `configure` 调用）；`SmsConfig` 按 `app.sms.provider` 建 `AliyunSmsGateway` 或 `FixedSmsGateway`（后者同时是 `SentSmsCodes` 的 bean）；`WechatConfig` 按 `app.wechat.provider` 建两个微信网关之一和 `RestClient.Builder`。`deploy/compose.yaml` 的 api 段加透传行（照限流那三行的写法，compose.yaml:68-74）：`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`、`APP_SMS_PROVIDER`、`APP_WECHAT_PROVIDER`、`APP_WECHAT_PUBLIC_BASE_URL`、`ALIYUN_SMS_ACCESS_KEY_ID`、`ALIYUN_SMS_ACCESS_KEY_SECRET`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`。透传的缺省语法：两个 provider 用 `${APP_SMS_PROVIDER:-fixed}`、`${APP_WECHAT_PROVIDER:-fixed}`；`FIELD_ENCRYPTION_KEY` 用必填写法 `${FIELD_ENCRYPTION_KEY:?请在 .env 里设置 FIELD_ENCRYPTION_KEY}`（照 `REGISTRATION_INVITE_CODE` 那一行，compose.yaml:67——缺了在编排起环境时就报错，不晚到容器里才炸）；其余的键裸 `${VAR}` 透传只对“application.yml 里缺省是空”的键成立（AccessKey 两个、签名、模板、`WECHAT_APP_ID/SECRET`——替身模式下真实网关不装配，无影响；真实网关忘了配 AccessKey 会在第一次发码时收到明确的 WARN，而不是启动失败拦住整个环境）；`APP_WECHAT_PUBLIC_BASE_URL` 在 application.yml 有缺省值，裸透传会在未设时传空串、经宽松绑定盖掉 yml 的缺省，回跳地址成了相对路径——compose 实际写 `${APP_WECHAT_PUBLIC_BASE_URL:-http://localhost:3000}`。`deploy/.env.example` 的键名清单补这些键（只加键名和注释，不含值）。

### 5.3 替身

- **落点分三处**（照 F-005 决策 04 的形态）：集成测试经 `@ActiveProfiles("test")`（support/IntegrationTest.java:23）按 `test` 配置起上下文（`AbstractIntegrationTest` 只注入数据源，AbstractIntegrationTest.java:1-16），`test` 不显式给 provider 就落到 application.yml 的缺省 `fixed`，全部 `@IntegrationTest` 自动用替身、不碰真实服务（测试规范第 49 行）；compose 测试栈由 `application-test.yml` 之外的 `.env.ci`（持续集成）或本机的 `.env.local` 显式设 `APP_SMS_PROVIDER=fixed`、`APP_WECHAT_PROVIDER=fixed`——与缺省同值，写显式是为了和测试服务器的显式 `aliyun`/`wechat` 形成对照，少一个“到底是谁的默认”的疑问；测试服务器的 `.env` 设真实值（compose 透传，照 F-005 的 `APP_EXCHANGE_PROVIDER` 那一行），替身/真实的切换是环境变量的事，代码不改。与 F-005 把 `fixed` 写进 application-test.yml 不同，本次的缺省放在三个 profile 共用的 application.yml：两个 provider 的替身是“本机与测试的默认、真实是例外”（安全设计第 9 章），写在主配置里 `local`、`test` 都不用重复，`application-test.yml` 也少两条与真实环境无关的键。
- **替身不持久**：`FixedSmsGateway` 的内存表随进程重启清空，验证码本来 5 分钟就过期（1.2.3 节），替身丢码的后果只是重发一条；`FixedWechatGateway` 无状态。
- **单元测试**：`AliyunSmsGateway` 只对“参数映射、`Code=OK` 判定、异常翻译”写单元测试（SDK 的请求/响应对象用真类，不打网络——不为此引 WireMock 或 MockWebServer，D09；硬约束也禁止）；`WechatOpenPlatformGateway` 的 URL 拼接和 `errcode` 分支用 spring-test 自带的 `MockRestServiceServer` 钉住（`RestClient` 的出网在测试里打到 mock 服务器，不加依赖，F-005 决策 03 的先例）。真 HTTP 替身不引；`endpoint` 可配的口子保留（1.4 节）。
- **端到端取码**：经 `GET /api/v1/test/sms/latest-code`（2.4 节）——端到端用例先注册账号、登录拿到会话，带着会话调测试接口取码再走页面表单（取码接口要登录，2.6 节的表）。

### 5.4 日志和脱敏

- `PhoneNumber.toString()` 是掩码（1.2.1 节）：`User` 聚合、应用服务的日志参数里出现手机号的地方拿到的已经是掩码；审计的 `target` 用 `masked()`（5.5 节）。
- Logback 的兜底规则（安全设计第 7 章第 3 条“用一条 Logback 的转换规则……再做一次掩码”，现在没有这条规则——logback-spring.xml:1-14 只有格式和 appender，安全设计第 7 章的“已实现”标注里没有它）：新增 `MaskingMessageConverter extends MessageConverter`（`shared/infrastructure/logging`，新增包），把消息里形如手机号的片段替换成掩码。正则写成两支：`(?<!\d)1[3-9]\d{9}(?!\d)`（11 位本体，`13812345678`）和 `(?<!\d)\+861[3-9]\d{9}(?!\d)`（E.164，`+8613812345678`——单条 `(?<!\d)1…` 盖不住它，11 位前面的 `6` 是数字，lookbehind 不成立）；合成一条即 `(?<!\d)(\+86)?1[3-9]\d{9}(?!\d)`。替换保留匹配里的国家码和号码的前 3 后 4（安全与隐私规范第 6 章第 2 条）：`13812345678` → `138****5678`，`+8613812345678` → `+86138****5678`；logback-spring.xml 加 `<conversionRule conversionWord="maskMsg" converterClass="…MaskingMessageConverter"/>`，pattern 里的 `%msg` 换成 `%maskMsg`。
- 请求日志不记正文、不记查询串是现状（安全设计第 7 章第 2 条已实现），不动；验证码、口令、密钥不进日志的既有纪律（CLAUDE.md:222）照旧——`FixedSmsGateway` 的 WARN 不打验证码的值，测试接口的响应里才有它。

### 5.5 审计

- `AuditAction`（现有 11 个取值，`account/domain/AuditAction.java`）加五个（新增，命名照现有的“动作完成时”风格）：`PHONE_BOUND`、`PHONE_UNBOUND`、`WECHAT_BOUND`、`WECHAT_UNBOUND`、`PASSWORD_RESET_BY_SMS`（运维重置的既有名字是 `PASSWORD_RESET_BY_OPERATOR`，短信的对应记法）；`V0023` 重建后的约束共 16 个取值（3.1 节）。
- `AuditLogService` 加五个记录方法（照 F-004 五个方法的写法，AuditLogService.java:71-127）：`recordPhoneBound(userId, maskedPhone, client, now)`、`recordPhoneUnbound(userId, maskedPhone, result, client, now)`、`recordWechatBound(userId, username, client, now)`、`recordWechatUnbound(userId, username, result, client, now)`、`recordPasswordResetBySms(userId, username, result, client, now)`。手机号一律掩码（需求第 11、36 条）；微信动作的对象是用户名（微信标识不进审计，需求第 21 条不显示标识的口径延伸）；找回密码失败也记（补充说明第 7 条“成功和失败各记一条”）：验证码校验失败的所有情形都记 `PASSWORD_RESET_BY_SMS`/`FAILURE`——用户不存在或没绑定时 `userId` 为 null、`target` 是输入的用户名，行存在时的失败也各记一条；口令规则的错误不记——没走到验证码。
- 迁移 `V0023` 放宽 `ck_audit_logs_action`（3.1 节）；`AuditActionsMigrationTest.LEGAL_ACTIONS` 跟着改（3.3 节）。正文的掩码口径与 `AuditLog.record` 的 64 码点截断（AuditLog.java:121-127）不冲突。
- 审计与落库同事务（安全设计第 10 章第 2 条的既有口径）：绑定、解绑、找回成功都在各自的落库事务里调用；找回失败、解绑密码错误在对应异常抛出前单独调（照 `PasswordService.change` 当前口令错误先记审计再抛的写法，PasswordService.java:73-77）。

### 5.6 限流

安全设计第 11 章“忘记密码和发送验证码的阈值随 F-006 的接口一起定”（安全设计.md:201）在这里定（补充说明第 2 条）：

| 范围 | 规则 | 实现 | 超出时 |
|---|---|---|---|
| `POST /auth/password-reset/code`、`POST /auth/password-reset` | 每个客户端地址每分钟 10 次，两条路径各一个限流器 | 复用 `InProcessRateLimiter` + `RateLimitFilter`（照登录、注册、邀请的既有做法，AccountConfig.java:51-82）：`RateLimitProperties` 加 `passwordResetCodePerMinute`、`passwordResetSubmitPerMinute`，`RateLimitFilter.limiterFor` 加两个路径分支（RateLimitFilter.java:97-114 的写法；路径按路由口径取，百分号编码绕不过——那套逻辑现成） | 429 + `Retry-After` + `RATE_LIMITED`（RateLimitFilter.java:75-85 现成的写出逻辑） |
| 绑定、解绑手机号/微信、发起授权（五条登录态路径） | 每个用户每分钟 10 次，共用一个限流器，键是用户标识 | 新过滤器 `AccountActionRateLimitFilter`（`account/infrastructure/ratelimit`）：`InProcessRateLimiter` 的键本来就是字符串（InProcessRateLimiter.java:72 的 `tryAcquire(String)`），传 `userId.toString()` 即可，不需要新限流器类。它不能放进现有的 `RateLimitFilter`——那个过滤器排在认证之前（SecurityConfig.java:50），拿不到用户；新过滤器插在 `SessionAuthenticationFilter` 之后（`SecurityConfig` 的 `addFilterBefore(UsernamePasswordAuthenticationFilter)` 按加入次序调用，SecurityConfig.java:51-53），从 `SecurityContextHolder` 读 `CurrentUser.userId`。没登录时它直接放行（后面的授权给 401）。配置 `RateLimitProperties` 加 `accountActionPerMinute` | 同上 429 |
| 按手机号的 60 秒一次、每天 10 条；按用户的每天 10 条 | 领域层核（FS-ACC-01 异常第 7 条） | 发送入口查 `verification_codes` 的行（1.5 节第 2 步、1.2.3 节的仓储计数），不在过滤器里 | 422 `ACC_SMS_TOO_FREQUENT`/`ACC_SMS_DAILY_LIMIT_REACHED` |
| 找回密码提交按用户名锁定 | 不做（补充说明第 2 条：“验证码输错 5 次就作废，找回密码不需要再按用户名锁定”） | — | — |

持续集成的 `.env.ci`：三个新阈值保持默认 10 不调大——5.9 节的预算算过，端到端一轮对每个限流器最多 2 次请求（默认 10 有 5 倍余量）；`.env.ci` 只加 `APP_SMS_PROVIDER=fixed`、`APP_WECHAT_PROVIDER=fixed`、`APP_WECHAT_PUBLIC_BASE_URL=http://localhost:8088`、`FIELD_ENCRYPTION_KEY=<ci 专用假值>`、`FIELD_ENCRYPTION_KEY_VERSION=1` 五行（假值性质同 `ci-only-password`，出现在仓库源码里）。限流键的内存上限：`InProcessRateLimiter` 每个 `MAX_TRACKED_ADDRESSES = 10000` 个键（InProcessRateLimiter.java:21），用户数远小于它，不需要调。

### 5.7 同源校验的加固、镜像缺省的配置、昵称的码点计数

三件前面 feature 留下的加固（需求第 41-44 条）：

**同源校验按 `Host` 比较**（F-001 遗留第 14 条、Q-40 补充第 1 条，D11）。现状：不带 `Sec-Fetch-Site` 又带 `Origin` 的分支比较 `Origin` 和 `request.getScheme()/getServerName()/getServerPort()`（SameOriginRequestFilter.java:96-124）——反向代理后面 Tomcat 按还原后的协议取默认端口（80/443），对外端口不是默认端口时（持续集成 8088）`Origin` 里的端口比不上，同源请求被 403（安全设计 3.2 节末尾、F-001 遗留第 14 条的记录）。改成：协议仍按还原后的 `request.getScheme()` 比；主机和端口改按 `Host` 请求头比——`Host` 是浏览器必然带的（HTTP/1.1 起），里面带着真实的对外端口（默认端口时浏览器省略）。解析规则：`Host` 缺失或解析不出（不含点号也不含合法主机字符的畸形值）按跨站处理；`Origin` 的端口（省略时按其协议的默认端口补）与 `Host` 的端口（省略时按还原协议的默认端口补）相等且主机相等才放行；`Origin` 带路径、查询串、userinfo、fragment 照旧按跨站（SameOriginRequestFilter.java:108-114 的既有检查保留）。测试改动：

- `SameOriginRequestFilterTest.originIsComparedWhenFetchSiteAbsent`（SameOriginRequestFilterTest.java:96-133，独立环境）：现有断言“同源放行、跨站拒绝、不带 Origin 放行”在 `Host == serverName:serverPort` 的场景下行为不变，不用改期望；新增四条——①`Host` 带非默认端口 `8088`、`Origin` 同端口同主机：放行（旧实现拒绝，这条钉住加固本身）；②`Host` 带 `8088`、`Origin` 无端口：拒绝（端口对不上）；③`Origin` 主机与 `Host` 主机不同但端口相同：拒绝；④`Host` 缺失、带 `Origin`：拒绝。
- `SameOriginRequestFilterIntegrationTest`（SameOriginRequestFilterIntegrationTest.java:33-55）的两条走真实过滤链的用例不变：它发的 `Origin` 就是 `http://localhost:{port}`，`Host` 由 HttpClient 自动带上且相等，加固前后都过。
- `SecurityRulesIntegrationTest.originIsCheckedWhenFetchSiteIsAbsent`（SecurityRulesIntegrationTest.java:139-183）不变：`ownOrigin` 与 `Host` 同值。
- 带文档的位置：安全设计 3.2 节的“这个限制计划在 F-006 消除”（安全设计.md:55）改成已实现的新说法（第 6 章第一张表）。

**镜像缺省的配置**（F-001 遗留第 4 条，D12）。现状：`application.yml:7` 的 `spring.profiles.default: local`，镜像里没有任何 profile 相关的设置（services/api/Dockerfile:24-37 的运行段只有用户、拷贝、入口点），不指定配置直接 `docker run` 镜像就带着 `local` 起来（接口文档公开、邀请码是公开默认值，F-001 遗留第 4 条）。改成：运行段加一行 `ENV SPRING_PROFILES_ACTIVE=test`（放在 `COPY` 之后、`ENTRYPOINT` 之前）——环境变量存在时 `spring.profiles.default` 不再生效；编排不受影响（compose 的 `SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE:-test}` 显式设置，compose.yaml:65，镜像的 ENV 被它覆盖，且取值相同）；本机 `bootRun` 不经镜像，不受影响。效果：裸跑镜像按 `test` 配置启动，`REGISTRATION_INVITE_CODE` 没有默认值（application-test.yml:11-12），启动即报缺配置的错误——不再“带着本机开发的那套起来”，而是起不来并给出明确原因（fail closed）。验证：本机构建镜像后不带环境变量 `docker run`，预期启动失败——裸跑先倒在数据库连接（`DB_URL` 有缺省值、指向不可达的库）；配一个可达的一次性替身库再裸跑，服务倒在 `FIELD_ENCRYPTION_KEY` 的 Base64 校验、错误消息点名这个环境变量（新配置遵循同一原则，5.2 节的表里 `test` 下必填的键；`REGISTRATION_INVITE_CODE` 在 `test` 配置下同样必须提供——F-001 起的行为，本次没有单独验证）；编排起的环境照常健康。

**昵称按码点计数**（F-001 遗留第 10 条，需求第 44 条）。现状：昵称长度只有请求对象上的 `@Size(max = 20)`（RegisterRequest.java:26，数 UTF-16 单元），聚合和数据库列都不查——含增补平面字符（如 emoji，一个占 2 个 UTF-16 单元）的昵称会被 `@Size` 多拒，而 `nickname varchar(20)` 列按码点算装得下（AuditLog.java:123 的码点口径是仓库的既有先例）。改成：`User.register`（User.java:75-93）加校验——昵称非空时 `codePointCount(0, length) > 20` 抛 `DomainException(GlobalErrorCode.VALIDATION_FAILED, "昵称最多 20 个字", List.of(new ErrorDetail("nickname", "SIZE", "昵称最多 20 个字")))`（照 `PasswordPolicyDomainService` 对口令长度的写法，PasswordPolicyDomainService.java:46-54）；请求对象的 `@Size(max = 20)` 放宽成宽松上限 `@Size(max = 200)`（照口令字段“`@Size(max = 200)` 只挡超长输入、规则交给领域层”的既有写法，RegisterRequest.java:25 的注释）——20 个码点最多 40 个 UTF-16 单元，200 的宽松上限不再多拒，权威的按码点校验在聚合里。写一条用例：20 个 emoji 的昵称注册成功、21 个码点被 422 拒（挂进 `RegistrationIntegrationTest`）。

### 5.8 定时任务

验证码和授权状态的清理（D14）：`AccountMaintenanceJobs`（AccountMaintenanceJobs.java:1-47）加一个方法，照现有两个清理任务的分工——job 只编排（`@Scheduled` 显式上海时区、当前时间取 `Clock`、删除行数记 INFO），事务的边界在应用服务的 purge 方法上（AccountMaintenanceJobs.java:13-14 的 javadoc 写明了这条分工：它把删除交给 `AuditLogService.purgeExpired`、`SessionService.purgeEnded`，AccountMaintenanceJobs.java:38、45）：

```java
/** 清过期的验证码和授权状态：expires_at 早于阈值的删掉，阈值是 now - app.retention.verification-code-days，每天 04:31（上海时间）。 */
@Scheduled(cron = "0 31 4 * * *", zone = "Asia/Shanghai")
public void purgeExpiredVerificationCodesAndAuthStates() { … }   // 两次删除合并一条 INFO
```

purge 方法放 `AccountSecurityService`（验证码和授权状态都是账号安全域的聚合，两个 purge 都加在这里，`@Transactional` 照代码规范 3.8 第 1 条只写在 application 层）：`purgeExpiredVerificationCodes(now)` 调 `VerificationCodeRepository.deleteExpiredBefore`，`purgeExpiredWechatAuthStates(now)` 调 `WechatAuthStateRepository.deleteExpiredBefore`。javadoc 和仓储方法名对齐：方法名承诺“按 `expires_at` 删”，用掉但未过期的行（验证码已消费、授权状态已消费）等 `expires_at` 到点随下一批一起删，不按消费时间单独删。

时刻 04:31：现有的三个清理任务在 03:17、03:43（AccountMaintenanceJobs.java:38、45）和 04:07（F-002 的交易清理，总体架构.md:226-230），错开排在后面；调度线程池 2 个线程（`SchedulingConfig`）足够。保留天数进 `RetentionProperties`（`verificationCodeDays`，默认 1，`@Min(1)` 照现有两个字段的写法，RetentionProperties.java:15-17）——验证码行只含散列和盲索引，没有复用价值，1 天足够排查用；`wechat_auth_states` 的过期行同一批删（两个仓储的 `deleteExpiredBefore` 各删各的，一次任务两次调用）。《总体架构》第 5 章任务表加一行（第 6 章第一张表）。不做独立的重新加密任务（补充说明第 8 条：M1 不做密钥轮换的任务）。

### 5.9 端到端和持续集成

- 新的 spec：`apps/web/e2e/account-security.spec.ts`，一个串行分组（`test.describe.serial`）、一条用例：`beforeAll` 经接口注册一个账号（`registerThroughApi` 会注销注册时自动登录的会话），页面上的登录在用例里做（`registerThroughApi`/`loginThroughUi` 的现成辅助，support.ts:41-62、138-164），用例步骤：①在账号安全页绑定手机号（填号 → 发码 → 经 `GET /api/v1/test/sms/latest-code` 取码 → 提交，看到“已绑定”和完整号码）；②退出登录；③进找回密码之前等 61 秒——先 `test.slow()`（给缺省 30 秒的三倍），再 `test.setTimeout(150_000)` 显式置这一条的总超时（扣掉 61 秒的等待剩 29 秒给页面交互；对着 Playwright 1.66.1 的实现核过：`slow()` 只乘三一次、`setTimeout` 置绝对值），再显式等待 61 秒（`page.waitForTimeout(61_000)`，带注释；`test.slow()` 本身不是等待）：绑定发码（第①步）和找回发码（第③步提交用户名触发）是同一个手机号，60 秒内只能发一次是规格定的（需求第 7 条），整套环境里没有可以拨的时钟，只能等窗口过去（`retries: 1` 重跑时等待照旧生效）；④忘记密码页输入用户名 → 看到掩码号码（提交已发第二条码）→ 经测试接口取码 → 设新密码 → 看到成功提示——不点“重发”：重发会撞上提交触发那条码的 60 秒窗口，第二次 422 是正确行为；⑤用新密码登录成功、旧密码失败（需求第 31 条“用新密码能登录，旧密码不能再登录”）。手机号用 `139` 开头的假号段拼随机尾数（安全与隐私规范第 12 章第 1 条：测试不用真实手机号；替身不发真短信）。
- 注册预算（照 [F-005 技术设计](../../F-005-multi-currency/design/README.md) 5.7 节的算法，基线是 F-005 合并后的现值：PR 冒烟 12、最坏 21；全量 15、最坏 37；注册限流 40）：新 spec 不标 `@smoke`（找回密码不在里程碑完成标志的流程清单里，那是 F-18 的分支而非 F-01/F-16 一级的走通项），PR 不受影响（12/21）；61 秒的等待不增注册次数，只影响全量那一次的时长；全量正常 1 遍 → 15 + 1 = 16 次；全量最坏“1 + 用例数”遍 = 2 遍 → 37 + 2 × 1 = 39 次，对限流 40 只留 1 的余量——**阈值从 40 调到 45**（留 6）。`ci.yml` 的注册预算注释按 16/39 改写，限流那一行的 40 改 45。预算注释落在八个文件（`ci.yml` 之外还有 `playwright.config.ts` 和各 spec 文件头，`e2e/support.ts`、`e2e/global-setup.ts` 的文件头也写着限流值——漏一处下一轮改预算的人就对不上账）。E2E-24 一轮的登录是 5 次（页面登录 2 次、取码接口经接口登录 2 次、旧密码失败 1 次），登录限流按它重估（持续集成里调到 80）。按 F-004 Task 17 的先例，实现时先用一次故意失败的运行数一遍再定稿注释。
- 新限流的预算：一轮端到端对 `password-reset/code`、`password-reset`、账号操作限流器各最多 2 次请求（正常 1 次加最坏重跑 1 次），默认阈值 10 够，不调（5.6 节）。每用户每天 10 条验证码：一条用例最多发 2 条（绑定一条、找回一条），最坏两遍 4 条，够。
- 微信绑定不进端到端：替身下的跳转和回调在集成测试里覆盖（`FixedWechatGateway` 的 URL 派生、回调的消费与重定向），端到端留给域名备案后的手工验收（需求补充说明第 4 条的遗留登记）。
- `ci.yml` 的 e2e 步骤本身不改（起环境的命令照旧）；改动只在 `.env.ci` 的 heredoc（5.6 节的五行）。

### 5.10 覆盖率门槛

整体加一条（补充说明第 6 条，产品负责人 2026-12-29 确认）。现状（2026-12-29 F-004 分支的全量运行）：整体行 98.2%、分支 94.6%；领域层之外分支低于 90% 的包只有四个、都是分支极少的包（`bookkeeping/api` 60% 共 6 个分支、`family/infrastructure` 78.6% 共 11 个、`shared/api` 83.1%、`config` 87.5%）。改 `build.gradle.kts` 的 `jacocoTestCoverageVerification`（build.gradle.kts:101-115，现在只有领域层类的一条）：加一条整体的规则——`element = "BUNDLE"`（整个接口服务算，不按包），`limit` 两条：`counter = "LINE"`、`minimum = 0.90`；`counter = "BRANCH"`、`minimum = 0.80`；现有领域层 `*.domain.*` 分支 90% 的类级规则照旧。门槛有 8 个点以上的余量，不会为数字补没有意义的测试。《测试规范》第 2 章第 3 条“其余部分暂不设硬性的门槛，M1 收尾时按实际情况再定”（测试规范.md:38-39）改写成整条的口径（第 6 章第一张表）；CLAUDE.md:44 的 check 说明句同步。

### 5.11 收尾要做的事

M1 的收尾在本 feature 里完成（需求第 45-49 条），设计上只定组织和落点，不写页面：

- **回归的清单怎么组织**：对照 `docs/product/里程碑.md` 4.2 节的完成标志（里程碑.md:122-126：F-01、F-02、F-03、F-04、F-16 走通；外币消费折算；汇兑损益；个人账本只对本人可见）逐条列进 `features/F-006-account-security/test-cases/`，标“回归”层级——自动化的部分引用各 feature 已有的用例（不重写）：个人账本隐私引用 F-004 测试与验收第 27 条（PER-I12、PER-I13，自动化，features/F-004-family/testing/README.md:78，它标注了自己是里程碑完成标志）；是否另补端到端层的验收条目，实现时按测试规范 4.3 的分层定。结果连同缺陷写进本 feature 的 `testing/README.md`。运维重置 + 临时密码必须先改密码的回归（需求第 33 条）已有 E2E-05（apps/web/e2e/auth.spec.ts:157-187），核对后引用。
- **遗留的清零**：六个 feature 测试与验收的遗留清单逐条过（第 6 章第二张表是本设计已认领的部分），级别“严重”的必须为零（需求第 47 条）；不处理的登记原因和去向。
- **里程碑的关闭**：验收通过后 `docs/product/里程碑.md` 的 M1 行填实际完成日、状态改已完成（里程碑.md:19-33 的总表），GitHub 上的 M1 里程碑关闭（7 个 issue 随各自 feature 关闭）；根 `README.md:24`、`CLAUDE.md:16`、`features/README.md` 索引（加 F-006 一行）的进度句同步。
- **手工验收的欠账**：MAN-08、MAN-19、MAN-25、MAN-33 和本 feature 的 MAN 条目依赖测试环境与 HTTPS：测试环境（issue #8）还没建好时登记为遗留、不阻塞里程碑关闭（需求第 49 条、补充说明第 12 条）；微信绑定的真实验收同口径（需求补充说明第 4 条）。
- **覆盖率门槛与文档同步**：5.10 节的规则和《测试规范》的改写随本 feature 的文档同步任务一起落（第 6 章第一张表）。

## 6. 对全局设计的影响

下面两张表是技术文档和规范要跟着改的地方。它们是已确认的文档，清单随技术设计呈给产品负责人（连同需求规格的四个产品规则），随这个 feature 的文档同步任务一起改，改动记入问题与澄清记录。“升到哪个版本”按各文档现在的修订记录估（都是按 F-005 已升过的一版再加一估的），动笔之前对着每份文档的修订记录再核一遍。

第一张：已确认的文档里要改的。

| 文档（现版本） | 位置 | 改成什么 | 升到哪个版本 |
|---|---|---|---|
| 问题与澄清记录（v0.14） | 新增条目 | 新增一条澄清（编号新取）：F-006 的四个产品规则（需求第 3 章第 1、3、5、6 条）、默认处理表、本设计第 6 章两张清单的确认结论（F-005 用的是 Q-44） | v0.15 |
| 安全设计（v0.8） | 3.2 节 | “这个限制计划在 F-006 消除”（安全设计.md:55）改写成已实现：不带 `Sec-Fetch-Site` 又带 `Origin` 的比较按 `Host` 请求头（协议按还原后的协议，主机和端口都按 `Host`；F-001 的 v0.6 更正里“端口是还原后协议的默认端口”的说法随本次更正） | v0.9 |
| 安全设计（v0.9，同一次） | 4.2 节、第 6 章、第 7 章、第 9 章、第 10 章、第 11 章、第 13 章 | 4.2 公开路径补：找回密码两条、微信回调；第 6 章“还没有实现”改已实现（手机号列、盲索引列、唯一约束在盲索引上、“规范化”是 E.164、属性转换器、密钥版本与轮换的口），微信标识明文补一句；第 7 章补 Logback 转换规则已实现、`PhoneNumber.toString` 是掩码；第 9 章密钥表补环境变量名（`FIELD_ENCRYPTION_KEY_VERSION`、`ALIYUN_SMS_ACCESS_KEY_ID/SECRET`、`APP_SMS_SIGN_NAME/TEMPLATE_CODE`、`WECHAT_APP_ID/SECRET`、`APP_WECHAT_PUBLIC_BASE_URL`、`APP_SMS_PROVIDER`/`APP_WECHAT_PROVIDER`）和“镜像缺省 `test` 配置”一句；第 10 章审计动作补五个；第 11 章限流补阈值表（5.6 节的口径）；第 13 章待定事项补一行“密钥轮换的重新加密任务（第 6 章第 6 条），M2 后排期” | （同上） |
| 数据模型（v0.8） | 3.4 节说明、第 4 章、第 5 章 | 3.4 节的用户级表清单补 `verification_codes`、`wechat_auth_states`（归属用户，规格之外）；补一句“敏感字段加密与盲索引的做法见安全设计第 6 章”（约定不在数据模型里，指向一次）；第 4 章 `users` 行核对后不变；第 5 章登记 F-006（`users`、`verification_codes`、`wechat_auth_states`、`audit_logs`） | v0.9 |
| 接口契约（v0.9） | 2.3 节、第 3 章、第 5 章 | 2.3 路径表核对后不变（找回密码挂在 `/auth/…`、账号安全挂在 `/users/me/…`，归属既有的两行）；第 3 章 F-001 行核对后不变，补 F-006 的 9 个接口（2.1、2.2、2.4 节）与 `GET /users/me` 的三个新字段，指向 F-006 技术设计第 2 章；第 5 章登记 F-006 | v0.10 |
| 总体架构（v0.7） | 3.8 节、第 5 章、第 7 章 | 3.8 节共享内核的内容清单补一条：“字段加密的实现 `AesGcmFieldCipher` 和日志里手机号掩码的转换规则 `MaskingMessageConverter` 放 `shared/infrastructure`（F-006 起；端口 `FieldCipher` 仍在 `shared/domain`）——共享内核从这里起有基础设施的部分，只放各模块共用的技术实现，不放业务规则”；第 5 章任务表加一行“清理过期的验证码和授权状态，每天 04:31（上海时间），来自 F-006”；第 7 章外部依赖表补“微信开放平台：网站应用的扫码授权（绑定微信），M1（FS-ACC-01），它不可用时绑定不可用、其余不受影响”一行；“短信服务”一行的用途和时机改成与 T-19 一致：“验证码（绑定手机号、找回密码），M1”——“登录方式用到短信时”与 Q-36/T-19“手机号和微信只做绑定”的措辞对不上 | v0.8 |
| 部署架构（v0.7） | 4.1 节、第 11 章 | 4.1 环境变量清单补 5.2 节的键（`FIELD_ENCRYPTION_KEY`、`FIELD_ENCRYPTION_KEY_VERSION`、`APP_SMS_PROVIDER`、`ALIYUN_SMS_ACCESS_KEY_ID`、`ALIYUN_SMS_ACCESS_KEY_SECRET`、`APP_SMS_SIGN_NAME`、`APP_SMS_TEMPLATE_CODE`、`APP_WECHAT_PROVIDER`、`WECHAT_APP_ID`、`WECHAT_APP_SECRET`、`APP_WECHAT_PUBLIC_BASE_URL`，键名与取值说明照 5.2 节的表，并写明持续集成的 `.env.ci` 两个 provider 是 `fixed`、测试服务器显式 `aliyun`/`wechat`）；4.1 或 4.2 补“镜像缺省 `SPRING_PROFILES_ACTIVE=test`（Dockerfile 的 ENV），编排显式设置不受影响”；第 11 章三个环境的差异表加“短信/微信网关”一行：开发 `fixed`（替身）、测试 `aliyun`/`wechat`（真实）、生产上线时另定（不得运行 `test` 配置） | v0.8 |
| 技术选型记录（v0.6） | T-19、T-21 的“影响”，新增 T-29 | T-19 补核实注记（追加不改旧记录）：微信授权 `code` 的有效期官方是 10 分钟、一次一用（微信开放平台的官方文档），redirect_uri 的域名必须与审核时填写的授权域名一致，接入不引微信 SDK、用 `RestClient` 直调两个 HTTP 接口；T-21 补核实注记：Java SDK 坐标 `com.aliyun:dysmsapi20170525:5.1.0`，`endpoint` 可配（阿里云的官方文档）；新增 T-29“字段的加密与盲索引”：AES-256-GCM（JDK 的 JCA）加密、HMAC-SHA256 盲索引、密钥 `FIELD_ENCRYPTION_KEY` 与版本号、列格式“版本：初始向量：密文”——算法安全设计第 6 章已定，选型记录补实现件与依赖（不引 Spring Security crypto 的理由） | v0.7 |
| 测试规范（v0.2） | 第 2 章覆盖率 | 第 3 条“其余部分暂不设硬性的门槛，M1 收尾时按实际情况再定”（测试规范.md:39）改成：“全部代码的行覆盖不低于 90%、分支覆盖不低于 80%（按整个接口服务算）；领域层（`domain` 包）里计算类的分支覆盖率不低于 90% 照旧”（产品负责人 2026-12-29 确认） | v0.3 |
| 代码规范（v0.8） | 3.2 节第 4 条 | “`shared` 不是业务模块，目前只有 `domain` 和 `api` 两部分，没有 `application` 和 `infrastructure`：共享内核里没有需要编排的用例，也不直接碰数据库和外部接口”（代码规范 3.2 节第 4 条）已经落后于代码（F-004 起有 `shared/application`），这次再落后一步（F-006 起有 `shared/infrastructure`）：改成“`shared` 现在有 `domain`、`api`、`application`、`infrastructure` 四部分：`application` 里只有请求上下文一类的公共类型和字段加密的配置（`FieldEncryptionProperties`，F-006 起），`infrastructure` 里只有各模块共用的技术实现（字段加密的实现、日志的掩码规则，F-006 起）；共享内核里没有需要编排的用例，也不直接碰数据库和业务的外部接口” | v0.9 |
| 《01-账号家庭与账本》（v0.3，产品规格，已确认） | FS-ACC-01 的目标与处理逻辑第 10 步 | 更正提案共两处，随新加的澄清条目确认：目标里“手机号和微信可以绑定到账号上，用于找回密码”改“手机号用于找回密码；微信先绑定，用途以后再定”（产品负责人 2026-12-29 确认）；处理逻辑第 10 步“在登录页选择忘记密码，输入手机号”改按 F-18 的写法“输入用户名，系统检查有没有绑定手机号，已绑定的显示掩码号码并发送验证码”（产品负责人 2026-12-29 确认，与《用户故事与操作流程》F-18 对齐） | v0.4 |
| `CLAUDE.md` | 16、44、122、140 行 | 44 行 check 的覆盖率句改“两条覆盖率底线（整体行 90%、分支 80%；领域层计算类分支 90%）”；122 行公开路径句补“找回密码的两条和微信回调”；140 行“手机号和微信的绑定、找回密码随 F-006”改成已实现的简述；16 行进度句随合并更新；101 行“现在有三部分”改“四部分”并补 `shared/infrastructure`（字段加密的实现、日志的掩码规则） | 只改内容、不升版本 |
| `docs/technical/README.md` | 文档一览表 | 一览表里六份升版的技术文档和技术选型记录的版本号改成新的 | 只改内容、不升版本 |
| `deploy/README.md` | 2.4 节 | “在本机跑整套环境”与测试服务器的指引补 5.2 节的键：本机 `.env.local` 与 `.env.ci` 两个 provider 设 `fixed`、`FIELD_ENCRYPTION_KEY` 的假值，测试服务器 `.env` 显式 `aliyun`/`wechat` 和真实密钥 | 只改内容、不升版本 |
| `deploy/.env.example` | 键名清单 | 补 5.2 节的键名和注释（不含值） | 只改内容、不升版本 |
| `services/api/README.md` | 环境变量表（33 行之后）、66、93-97、106、150 行（行号是 F-005 合并前的；F-005 也会改这份） | 环境变量表补 `FIELD_ENCRYPTION_KEY`（`local` 有公开假值；`test` 下必须由环境变量提供，没有它服务起不来）、`FIELD_ENCRYPTION_KEY_VERSION`（默认 1）、`APP_SMS_PROVIDER` / `APP_WECHAT_PROVIDER`（默认 `fixed`，替身）几行；66 行 `account/` 的说明补“手机号和微信的绑定、找回密码”；93-95 行的表补 `shared/infrastructure` 一行（字段加密的实现、日志的掩码规则），97 行“所以它没有 `infrastructure`……”改成“`shared/infrastructure` 只放各模块共用的技术实现，不碰数据库和业务的外部接口”；106 行公开路径补“找回密码、微信回调”；150 行功能范围表里 01 的说明补“手机号和微信的绑定、找回密码” | 只改内容、不升版本 |
| `apps/web/README.md` | 48、75 行（行号是 F-005 合并前的） | 48 行 `account-settings/` 的说明“修改密码、会话列表”改“账号安全：手机号和微信的绑定、修改密码、会话列表”；75 行 e2e 清单补“账号安全” | 只改内容、不升版本 |

核对后不改的：`接口设计`（5.3 节模块码清单里 `ACC` 已有；错误响应、状态码的口径沿用，`ACC_SMS_SEND_FAILED` 走业务码一律 422 的既有口径）；`数据库规范`（迁移只追加、命名、CHECK 的做法全部照既有条款，无新约定）；`代码规范`（掩码、日志的纪律在安全与隐私规范里，无新条款——3.2 节第 4 条的说法随第一张表更正）。

第二张：前面 feature 留下的、这次顺手改的。

| 出处 | 改什么 |
|---|---|
| F-001 遗留第 4 条（镜像缺省回落 `local`） | Dockerfile 加 `ENV SPRING_PROFILES_ACTIVE=test`（5.7 节，D12）；清单标注“已处理” |
| F-001 遗留第 10 条（昵称按 UTF-16 计数） | 聚合加码点校验、`@Size` 放宽为宽松上限（5.7 节第三件）；标注“已处理” |
| F-001 遗留第 14 条（同源校验按端口误拒） | 过滤器比较改按 `Host` 请求头，测试断言的改动清单见 5.7 节（D11）；安全设计 3.2 的说法随第一张表更正；标注“已处理” |
| F-002 遗留第 11 条（记账入口 `a` 包 `button`，9 处） | 换成共享的 `AppLinkButton`（`Button` 带 `href`，走客户端导航） |
| F-002 遗留第 12 条（vitest 配置按 CommonJS 加载的提示、`pnpm start` 的 standalone 提示、接口文档响应媒体类型 `*/*`） | `vitest.config.ts` 改成 `.mts`；`start` 脚本按提示改用 standalone 产物；springdoc 的响应媒体类型统一声明 `application/json` |
| F-002 遗留第 13 条（幂等 409 后要离开表单才能重交） | 表单在收到 409 时生成新幂等键允许直接重交（前端行为，F-002 的决策 06 的 UX 补口） |
| F-002 遗留第 14、15 条（端到端贴 antd 内部结构的选择器；未登录请求逐条带堆栈的告警） | 选择器与 F-003 第 17、F-004 第 17 条整批换成读 `aria-controls`/可访问名的写法；`RestAuthenticationEntryPoint` 的告警降为不带堆栈的 DEBUG（未登录探活是常态路径） |
| F-003 遗留第 6 条（接口文档不声明错误响应；流水列表 `page` 无上限） | 新增接口逐个声明错误响应（本设计的 9 条新接口起头）；存量接口在收尾任务里补高频几条；`page` 加服务端上限（照 `pageSize` 上限 100 的先例） |
| F-003 遗留第 7 条（四处“等宏任务”的测试写法、两个日期校验器近似重复） | 收拢成共享的等待辅助与单一校验器 |
| F-003 遗留第 9 条（分类下拉图标与名称无间距） | 选项模板补间距样式 |
| F-003 遗留第 10 条（日期范围手输文本框，换选择器要引 `dayjs`） | **已确认换**（产品负责人 2026-12-29 确认，需求补充说明第 14 条；D16）：`TransactionFilters` 的两个日期文本框换成 antd 的 `DatePicker`，`dayjs` 提为前端的直接依赖（版本与 antd 的传递依赖一致），地址栏参数和接口不变（做法见 4.5 节）；标注“已处理” |
| F-003 遗留第 16 条（首页合计含已归档账户无说明） | 合计旁注一行说明（照流水页“已归档”的注明写法） |
| F-004 遗留第 4 条（跨账本的流水详情 500 不是 404） | **已确认改**（产品负责人 2026-12-29 确认，需求补充说明第 14 条）：改的是前端详情页——`app/(app)/transactions/[transactionId]/page.tsx` 接住取这一笔的失败，“不在当前账本”和“不存在”两种响应都走 Next 的 `notFound()` 显示 404 页；接口的行为不变（做法见 4.6 节）；标注“已处理” |
| F-004 遗留第 6 条（档案表单开着时行上的归档、删除仍可点） | 表单开着时禁用行上的动作 |
| F-004 遗留第 7 条（时间显示服务端/客户端时区闪变） | 时间统一在客户端水合后格式化，服务端渲染只出统一的原始串（沿用 `formatDateTime` 的单一实现） |
| F-004 遗留第 16 条（本机 IPv6 来源地址的展开记法） | 记录来源地址前规范化为压缩记法（一个小工具加测试——`InetAddress.getHostAddress()` 不压缩零，要按 RFC 5952 自己压；输入不含冒号不进 `InetAddress.getByName`、不做 DNS 解析）；E2E-10 的正则核对 |

## 修订记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v0.1 | 2026-12-29 | 首次写成，评审通过；过程和问题清单见[设计评审](评审.md) |
| v0.2 | 2026-12-30 | 执行期更正随文档同步（F-006 的 Task 12；提案清单 A 组、B 组产品负责人 2026-12-30 答复“全部按建议改”）：迁移编号对调——审计放宽是 `V0023`（Task 3 落地）、微信建表是 `V0024`（Task 4 落地），3.1、3.2、5.5 节跟着改（A10）；1.2.3 节 `recordFailedAttempt` 的签名加时刻、到阈值同一语句作废，仓储补 `findLatest`，1.5 节第 3 步写明 REVOKED 与 INVALID 的区分（A12、B1）；1.3 节转换器改 `@Converter(autoApply = true)`、`BeanContainer` 试通（Spring Boot 4.1.4 自动注册 `SpringBeanContainer`），静态持有者没有落（A13、B9）；1.4、1.8 节补 `AliyunSmsSender`/`AliyunSdkSmsSender`、`SmsSendFailedException`，`WechatProperties` 挪到 `account/application`（B2、B3、B4）；1.6 节撞约束的翻译在编排层围着落库事务捕获、由 `UserService` 的替身钉，“先发码的账号在校验就失败”的口气放宽为多数分支（B5）；5.2 节 compose 的裸透传口径只对 application.yml 缺省是空的键成立、`APP_WECHAT_PUBLIC_BASE_URL` 带缺省（B6）；5.5 节写清找回失败审计的口径（B7）；5.7 节镜像裸跑的预期改成核实过的次序、`REGISTRATION_INVITE_CODE` 单独一句（A15）；5.8 节清理任务改名 `purgeExpiredVerificationCodesAndAuthStates`（B8）；5.9 节预算注释八个文件、E2E-24 的登录 5 次、③ 的超时口径（先 `test.slow()` 再 `test.setTimeout(150_000)`）、`beforeAll` 的说法按实现更正（B14、B15）；4.6 节详情 404 按接口实际（“不在当前账本”与“不存在”是同一份 404 + `NOT_FOUND`，前端按 `code` 判，B13）；第 6 章第二张表 IPv6 的“一行改动”改成小工具加测试（A14）；第 6 章代码规范那一行的目标文本补上字段加密的配置 `FieldEncryptionProperties`（A23，文档同步的评审查出原句与代码不符） |
| v0.3 | 2026-12-30 | 整条分支评审后的修复轮（执行记录的整体评审）：1.8 节 `account/application` 加包内类 `VerificationCodeRules`——评审 A 路的重要一条，`checkQuotas` 和 `hmac` 在 `AccountSecurityService`、`PasswordResetService` 里逐字重复两份，抽成一个类（两个服务在构造器里各建一个，构造器签名不变，不是 bean）；其余章节不动 |
| v0.4 | 2026-12-31 | 合并后的更正（PR #34；整条分支评审 A 路的轻微一条，产品负责人 2026-12-31 确认）：1.6 节写明绑定路径没有可用的行时照 1.5 节第 3 步区分输错作废与无效（之前一律报作废）；新增 BND-I21，BND-C03 的允许码改成三个；其余章节不动 |
