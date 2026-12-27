# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.4 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-26） |
| 依据 | 技术设计 v0.5、测试用例 v0.5 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：用户凭注册邀请码用用户名和密码注册、登录，拥有一个带预置分类的个人账本；会话、限流、审计日志、权限矩阵、OpenAPI 的契约和前端的选型一起落地。

**做法**：接口服务按 DDD 分层，先做领域模型和迁移，再做过滤链，再做用例和接口；前端先落选型和登录态，再做页面；最后接部署、持续集成和技术文档。每个任务结束时两个代码库的检查都是通过的。

**技术栈**：Java 21、Spring Boot 4.1.4、Spring Security 7.1、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、TypeScript 6.0.3、Ant Design 6.7.5、TanStack Query 5.108.10、Vitest、Playwright。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)，下文用“ACC-I01”这样的编号指它们。

## 1. 全局约束

每个任务的要求都包含这一节。出处用链接标出。

**分支与提交**（[分支与提交](../../../standards/分支与提交.md)）

- 两个代码库都在分支 `feature/f-001-sign-in-and-ledger` 上做，负责人是助手。
- 提交信息是 `<类型>(<范围>): <一句话说明>`，中文，以动词开头，不超过 50 个字。脚注写 `Refs: #13` 和 `Feature: F-001`；issue 到验收通过才关闭，所以不用 `Closes`。
- 一次提交只做一件事；格式化和逻辑修改分开提交。每个任务结束提交一次。

**提交之前的检查**（在各自的目录里执行）

- 接口服务：`./gradlew spotlessApply check`。连接数据库的测试需要 Docker；本机用 colima，先导出 `DOCKER_HOST=unix:///Users/lixiaoyi/.colima/default/docker.sock` 和 `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`（[部署](../../../deploy/README.md) 2.3 节）。
- 前端：`pnpm format && pnpm lint && pnpm typecheck && pnpm test`。
- 改过 Markdown：在仓库根目录执行 `python3 scripts/check-docs.py`。

**分层**（[代码规范](../../../standards/代码规范.md) 3.3 到 3.10，由 [ArchitectureRules](../../../services/api/src/test/java/io/github/cwowhappy/familyfinance/architecture/ArchitectureRules.java) 强制）

- 依赖只能顺着 `api → application → domain ← infrastructure`。领域层不依赖 Spring、Jackson 和 Servlet 的包，JPA 的注解可以用；领域层里的类一律不加 Spring 的注解（`@Service`、`@Component` 都会被 ArchUnit 拦下）。领域服务、网关的实现在 `config` 里用 `@Bean` 装配；应用服务（`application` 包里）才加 `@Service`。
- 接口层不碰领域对象：应用服务返回给 Controller 的一律是 DTO 或 `String` 这类的值。
- `@Transactional` 只写在应用层类的公开方法上。口令的散列和校验一次要几十毫秒，必须放在事务外面（代码规范 3.8 第 4 条）。所以**编排用的服务不加事务**（`AuthService`、`PasswordService`、`PasswordResetService`），事务边界在它们调用的协作者（`UserService`、`SessionService`、`AuditLogService`、`LedgerService`）的公开方法上。不要在一个类里自己调用自己的事务方法，那样事务不生效。
- 应用服务不碰 `SecurityContextHolder` 和 `HttpServletRequest`：当前的用户由 Controller 里 `CurrentUser` 类型的参数接进来（`CurrentUserArgumentResolver` 按参数的类型解析，没有这个注解），地址和客户端由 Controller 读出来包成 `ClientInfo` 传进来。
- 模块之间只调用对方应用层的服务，传 DTO。`account` 调 `ledger` 的 `LedgerService`，`ledger` 调 `bookkeeping` 的 `CategorySetupService`。
- 安全过滤链里的过滤器出错时自己写响应，用 `RestApiErrorWriter.write(response, status, code, message, details)`，不抛异常指望 `GlobalExceptionHandler`（它只管 `DispatcherServlet` 里的异常）。

**命名**（代码规范 3.12）

- 应用服务 `XxxService`，领域服务 `XxxDomainService`（放在 `domain/service`），端口 `XxxGateway`、实现 `XxxAdapter`，仓储 `XxxRepository`、实现 `XxxRepositoryImpl`，Spring Data 的接口 `JpaXxx`（只在基础设施层里用），DTO 用 record、以 `Request`、`Response` 结尾，领域异常 `XxxException`（放在模块的 `domain/exception`）。
- 登录的账号是 `User`，`Account` 专指资金账户。

**错误**（[接口设计](../../../standards/接口设计.md) 第 5 章）

- 领域异常继承 `DomainException`。业务规则的错误码定义在模块的 `domain/exception/AccountErrorCode`，一律 422；只有 `GlobalErrorCode` 的取值会变成别的状态码。
- 过滤器里的拒绝访问（跨站、限流、必须先改密码）都由过滤器自己写出 403 或 429，不靠抛异常：自定义的过滤器排在 `ExceptionTranslationFilter` 的上游，抛出的异常没人接，会变成 500。

**时间**

- 当前时间一律从注入的 `Clock` 取。应用里的 `Clock` 截断到微秒（Task 1），和 PostgreSQL 的 `timestamptz` 一致，否则测试会在本机通过、在持续集成上失败（[CLAUDE.md](../../../CLAUDE.md)）。聚合里的 `Clock` 不保存，从数据库读出之后在 `@PostLoad` 里补回来，写法照[样例](../../../services/api/src/test/java/io/github/cwowhappy/familyfinance/sample/domain/SampleItem.java)。
- 测试里控制时间用 `support/TestClock`（Task 3）。

**数据库**（[数据库规范](../../../standards/数据库规范.md)、[数据模型](../../../docs/technical/数据模型.md)）

- 迁移用 SQL 写，放在 `services/api/src/main/resources/db/migration`，文件名 `V<四位序号>__<英文描述>.sql`，文件第一行注释写 `-- F-001 …`。列、类型、可空、索引和约束照技术设计 3.2 节，索引和外键按规范命名。
- Hibernate 只做核对（`ddl-auto: validate`），所以**新实体和它的迁移在同一个任务里提交**，否则其它集成测试启动不了。
- 聚合的标识在构造时由应用生成（决策 13），JPA 映射成应用赋值的主键，不用 `@UuidGenerator`。

**测试**（[测试规范](../../../standards/测试规范.md)）

- Java 的测试方法名用英文，`@DisplayName` 写中文。前端的 `it('…')` 写中文。
- 连数据库的测试：类上标 `@IntegrationTest` 并继承 `AbstractIntegrationTest`，请求用 JDK 的 `HttpClient` 发到 `local.server.port`（和现有的 [ApiEndpointsIntegrationTest](../../../services/api/src/test/java/io/github/cwowhappy/familyfinance/shared/api/ApiEndpointsIntegrationTest.java) 一样）。只用替身、不连数据库的参数校验用例，用 MockMvc 的独立环境加 `GlobalExceptionHandler`。
- 用例之间互不依赖：每条用例自己造数据，客户端的地址用 `support/TestClients` 分配（Task 3）。
- 实现了业务规则的方法和对应用例上，用注释写出编号（FS、BR、GR、安全设计的节号）。
- 覆盖率的底线是领域层每个类的分支覆盖率不低于 90%（JaCoCo 按类检查，`./gradlew check` 会验证）。

**前端**（[代码规范](../../../standards/代码规范.md) 第 4 章）

- `src/app/` 只放路由，页面内容在 `src/features/<功能>/`。默认是服务端组件，有状态和交互的部分才写 `'use client'`。
- 请求一律走 `apiClient` 或 `serverRequest`。`src/` 里不写 `console`，不用 `localStorage`、`sessionStorage`、`indexedDB`。
- 接口的类型从 `services/api/openapi.json` 生成（`pnpm gen:api`），生成的文件 `src/lib/api/types.gen.ts` 纳入版本管理，不格式化、不检查。

**本机的硬约束**（[部署](../../../deploy/README.md)）

- 本机 5432 端口上已有的 `family_finance` 库不是本项目的，不能碰。本项目的开发库是 5433 端口的 `familyfinance`。
- 不改 `~/.gradle/init.gradle`。仓库是公开的，密钥、公网地址、真实数据不进仓库，`deploy/backups/` 不进仓库。
- npm 配的是国内镜像，`pnpm audit` 要加 `--registry=https://registry.npmjs.org`。
- 已确认的文档（`docs/technical`、`standards`）只在 Task 22 改，而且要等产品负责人确认技术设计第 6 章的改动清单之后。

## 2. 重点关注

规格隐含、但容易漏测的五种情形。每一项都挂到了负责它的任务上。

1. Cookie 里的令牌是畸形的值（空串、不是 base64url、解码后不是 32 个字节、超长）时返回 401，不是 500，也不查库。ACC-I55，Task 5。
2. 锁定期里继续输错密码，锁定的时间不延长，15 分钟之后一定能解锁。ACC-U06，Task 2。
3. 注册进行到一半失败（例如复制分类时出错），不留下面没有账本的用户。ACC-I57，Task 10。
4. 两个请求并发注册同一个用户名，恰好一个成功，另一个是 422 `ACC_USERNAME_TAKEN`，不是 500。ACC-I58，Task 10。
5. 超长的客户端标识和 IPv6 的地址能存得下，不报错。ACC-I56，Task 10。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | UUIDv7 的生成器和公共的时钟 | `services/api` | `feature/f-001-sign-in-and-ledger` | 助手 | 未开始 |
| 2 | 用户聚合、口令的规则与散列 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | 会话与审计日志 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | 跨站请求伪造的过滤器 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 会话的认证、当前用户、安全配置 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 限流 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 账本与权限矩阵 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 预置分类和复制 | `services/api` | 同上 | 助手 | 未开始 |
| 9 | 账本的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 10 | 注册、登录、退出 | `services/api` | 同上 | 助手 | 未开始 |
| 11 | 当前用户、修改密码、会话管理 | `services/api` | 同上 | 助手 | 未开始 |
| 12 | 运维命令重置密码 | `services/api` | 同上 | 助手 | 未开始 |
| 13 | 定时清理 | `services/api` | 同上 | 助手 | 未开始 |
| 14 | OpenAPI 的契约、依赖锁定和漏洞扫描 | `services/api`、`scripts`、`ci` | 同上 | 助手 | 未开始 |
| 15 | 前端的选型落地 | `apps/web` | 同上 | 助手 | 未开始 |
| 16 | 前端的登录态和各功能的接口调用 | `apps/web` | 同上 | 助手 | 未开始 |
| 17 | 登录、注册、忘记密码 | `apps/web` | 同上 | 助手 | 未开始 |
| 18 | 应用外壳、首页、改密码页 | `apps/web` | 同上 | 助手 | 未开始 |
| 19 | 账号安全页 | `apps/web` | 同上 | 助手 | 未开始 |
| 20 | 端到端测试 | `apps/web` | 同上 | 助手 | 未开始 |
| 21 | 部署和持续集成 | `deploy`、`ci` | 同上 | 助手 | 未开始 |
| 22 | 更新技术文档、规范和各处的 README | `docs`、`standards`、`deploy`、两个代码库的 README | 同上 | 助手 | 未开始 |
| 23 | 收尾：状态、推送并开 PR | 全部 | 同上 | 助手 | 未开始 |

Task 1 到 14 在 `services/api` 下执行，15 到 20 在 `apps/web` 下执行。下文写“跑 X”指运行该任务的“怎么验证”里的命令。

包根 `io.github.cwowhappy.familyfinance` 在下文省略，主代码的路径省略 `services/api/src/main/java/`，测试的路径省略 `services/api/src/test/java/`。

## 4. 每个任务的细节

### Task 1：UUIDv7 的生成器和公共的时钟

- **改哪些文件**：
  - 新建 `shared/domain/UuidV7Generator.java`
  - 新建 `config/DomainConfig.java`
  - 测试 `shared/domain/UuidV7GeneratorTest.java`
- **产出的接口**（Task 2、7、8、9、10、12 都要用）：

```java
public final class UuidV7Generator {
  public UuidV7Generator(Clock clock);   // 纯 Java，线程安全，不依赖 Spring
  public UUID next();                    // 48 位毫秒时间戳、12 位随机、版本 7、62 位随机，一共 74 位随机
}

@Configuration(proxyBeanMethods = false)
public class DomainConfig {
  @Bean Clock clock() { return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000)); }
  @Bean UuidV7Generator uuidV7Generator(Clock clock) { return new UuidV7Generator(clock); }
}
```

- **要写的测试**（`UuidV7GeneratorTest`，ACC-U13）：
  - `generatesVersion7WithRfcVariant`「生成的标识是版本 7、RFC 的变体」：1000 个 `next()`，每个 `version()` 是 7、`variant()` 是 2。
  - `doesNotGoBackwardsWithTime`「时钟往前拨，标识不减」：时钟从 T0 拨到 T0 加 1 秒，后一个按无符号比较大于前一个。
  - `isUniqueWithinOneMillisecond`「同一个毫秒里生成的互不相同」：时钟固定，生成 1000 个，`HashSet` 的大小是 1000。
- **怎么验证**：`./gradlew test --tests '*UuidV7GeneratorTest'` 输出 `BUILD SUCCESSFUL`；`./gradlew check` 通过。
- **步骤**：
  - [ ] 写上面三个测试，跑 `./gradlew test --tests '*UuidV7GeneratorTest'`，确认因为类不存在而失败
  - [ ] 实现 `UuidV7Generator` 和 `DomainConfig`
  - [ ] 跑同一个命令，确认通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增 UUIDv7 标识生成器和微秒精度的时钟`

### Task 2：用户聚合、口令的规则与散列

- **改哪些文件**：
  - 新建 `account/domain/` 下的 `User.java`、`Username.java`、`UserStatus.java`、`PasswordHashGateway.java`、`UserRepository.java`
  - 新建 `account/domain/service/PasswordPolicyDomainService.java`
  - 新建 `account/domain/exception/` 下的 `AccountErrorCode.java`、`InviteCodeInvalidException.java`、`UsernameTakenException.java`、`PasswordWeakException.java`、`PasswordEqualsUsernameException.java`、`InvalidCredentialsException.java`、`AccountLockedException.java`、`WrongCurrentPasswordException.java`
  - 新建资源 `services/api/src/main/resources/account/weak-passwords.txt`
  - 新建 `account/infrastructure/security/Argon2PasswordHashAdapter.java`
  - 新建 `account/infrastructure/persistence/JpaUsers.java`、`UserRepositoryImpl.java`
  - 新建 `config/AccountConfig.java`；修改 `config/DomainConfig.java`（装配 `PasswordPolicyDomainService`）、`build.gradle.kts`、`src/main/resources/application.yml`、`application-test.yml`
  - 新建迁移 `V0002__create_users.sql`
  - 测试 `account/domain/UsernameTest.java`、`UserTest.java`、`account/domain/service/PasswordPolicyDomainServiceTest.java`、`WeakPasswordListTest.java`、`account/infrastructure/security/Argon2PasswordHashAdapterTest.java`、`account/UsersMigrationTest.java`
- **用到的接口**：`UuidV7Generator.next()`、`Clock`、`DomainException(ErrorCode, message)`、`DomainException(ErrorCode, message, List<ErrorDetail>)`、`ErrorDetail(field, code, message)`、`GlobalErrorCode.VALIDATION_FAILED`
- **产出的接口**：

```java
public record Username(String value) {
  public static Username of(String raw);   // 正则 ^[A-Za-z][A-Za-z0-9_]{2,31}$，存成小写；不合法抛 IllegalArgumentException
}

@Entity @Table(name = "users")
public class User {
  public static final int MAX_FAILED_ATTEMPTS = 5;
  public static final Duration LOCK_DURATION = Duration.ofMinutes(15);
  public static User register(UUID id, Username username, String passwordHash, String nickname, Instant now);
  // nickname 传 null 时取“用户”加标识字符串的后四位
  public boolean matches(String rawPassword, PasswordHashGateway gateway);
  public void recordLoginFailure(Instant now);   // 到第 5 次时 lockedUntil = now 加 15 分钟；之后不再延长
  public boolean isLockedAt(Instant now);
  public void recordLoginSuccess();
  public void changePassword(String newPasswordHash);          // 同时取消“必须先改密码”
  public void resetPasswordByOperator(String tempPasswordHash); // 标记必须先改密码，清零计数
  // 只读：getId()、getUsername()、getPasswordHash()、getNickname()、getStatus()、
  //       isPasswordChangeRequired()、getCreatedAt()
}

public interface PasswordHashGateway { String hash(String raw); boolean matches(String raw, String encoded); }
public interface UserRepository {
  User save(User user);
  Optional<User> findById(UUID id);
  Optional<User> findByUsername(Username username);
}

// 领域层不依赖 Spring：不加 @Service，在 DomainConfig 里用 @Bean 装配
public class PasswordPolicyDomainService {
  public void validate(String rawPassword, String username);
  // 长度 8 到 64 个码点：不足或超出抛 DomainException(VALIDATION_FAILED, "密码必须是 8 到 64 个字符",
  //   [ErrorDetail("password", "SIZE", "密码必须是 8 到 64 个字符")])
  // 等于用户名（不分大小写）抛 PasswordEqualsUsernameException
  // 在弱口令清单里（都转小写比较）抛 PasswordWeakException
}

public enum AccountErrorCode implements ErrorCode {
  ACC_INVITE_CODE_INVALID, ACC_USERNAME_TAKEN, ACC_PASSWORD_WEAK, ACC_PASSWORD_EQUALS_USERNAME,
  ACC_INVALID_CREDENTIALS, ACC_ACCOUNT_LOCKED, ACC_WRONG_CURRENT_PASSWORD, ACC_PASSWORD_CHANGE_REQUIRED
}
// AccountLockedException(Duration remaining) 的说明是“尝试的次数太多，请 N 分钟后再试”，N 向上取整
```

  `weak-passwords.txt` 取 SecLists 仓库的 `Passwords/Common-Credentials/10-million-password-list-top-10000.txt`（MIT 许可）：去掉不足 8 个字符的行、转成小写、去重。优先从 jsDelivr 的镜像取（`https://cdn.jsdelivr.net/gh/danielmiessler/SecLists@master/Passwords/Common-Credentials/10-million-password-list-top-10000.txt`），不行再从 raw.githubusercontent.com 取；文件第一行用注释写出来源和许可。两处都取不到就把情况报告上来，不要自己编一份清单。

  `V0002__create_users.sql` 建 `users`：列、类型、`CHECK` 和唯一约束照技术设计 3.2 节的 `users`（`username` 另加格式和全是小写的 `CHECK`，`failed_login_count >= 0`）。`build.gradle.kts` 加 `implementation("org.bouncycastle:bcprov-jdk18on:1.87")`。`application.yml` 加 `app.security.password.argon2`（盐 16 字节、散列 32 字节、内存 19456 KiB、迭代 2、并行 1），`application-test.yml` 把内存和迭代换成 256 和 1；`AccountConfig` 读这组参数并产出 `PasswordHashGateway`。

- **要写的测试**：
  - `UsernameTest`（ACC-U01、ACC-U02）：`acceptsValidAndLowercases`「合法的用户名通过，存成小写」；`rejectsInvalid`「不合法的用户名抛异常」，表驱动：`a1`、33 个字母、`1abc`、`_abc`、`ab c`、`a-b`、`张三三`、`ｚｈａｎｇ`、` zhang`、空串。
  - `UserTest`（ACC-U03 到 ACC-U09）：`defaultNicknameUsesLastFourOfId`（ACC-U03）、`keepsGivenNickname`（ACC-U04）、`matchesChecksPasswordThroughGateway`（ACC-U05，替身的调用次数是 1）、`locksOnFifthFailureForFifteenMinutes`（ACC-U06，4 次后没锁；第 5 次后再失败 2 次，`isLockedAt(T0 加 14 分钟)` 是 true，`isLockedAt(T0 加 15 分钟)` 是 false）、`loginSuccessClearsLockAndCount`（ACC-U07）、`changePasswordClearsFlag`（ACC-U08）、`operatorResetSetsFlagAndClearsCount`（ACC-U09）。
  - `PasswordPolicyDomainServiceTest`（ACC-U10 到 ACC-U12）：表驱动 `rejectsWrongLengthByCodePoints`（ACC-U10：7、8、64、65 个字符和 32 个表情）、`rejectsPasswordEqualToUsernameIgnoringCase`（ACC-U11）、`rejectsWeakPasswordIgnoringCase`（ACC-U12）。
  - `WeakPasswordListTest`（ACC-U22）：`linesAreLongEnoughLowercaseAndDistinct`「清单每一行不短于 8 位、是小写、不重复」。
  - `Argon2PasswordHashAdapterTest`（ACC-U21）：`hashesWithRandomSaltAndPhcFormat`「两次散列不同、都以 `$argon2id$` 开头、都能通过校验」、`verifiesHashMadeWithOtherParameters`「参数调高之后旧的散列值照样能校验」。
  - `UsersMigrationTest`（`@IntegrationTest`，ACC-D06、ACC-D11、ACC-D12 的 `users` 部分）：`uniqueUsernameIsEnforced`「用户名重复被拒绝」、`lowercaseIsEnforced`「大写的用户名被拒绝」、`repositoryRoundTripsUser`「保存后按标识和用户名都能读回，字段一致」。
- **怎么验证**：`./gradlew test --tests '*account*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写上面的单元测试，跑 `./gradlew test --tests '*UsernameTest' --tests '*UserTest' --tests '*PasswordPolicyDomainServiceTest'`，确认失败
  - [ ] 实现领域模型、端口、清单文件和领域服务，跑到通过
  - [ ] 写 `Argon2PasswordHashAdapterTest` 和 `UsersMigrationTest`，跑，确认失败
  - [ ] 加依赖和配置，实现适配器、仓储和迁移，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增用户聚合、口令规则和 Argon2id 散列`

### Task 3：会话与审计日志

- **改哪些文件**：
  - 新建 `account/domain/` 下的 `Session.java`、`SessionToken.java`、`AuditLog.java`、`AuditAction.java`、`AuditResult.java`、`LoginFailureGateway.java`、`SessionRepository.java`、`AuditLogRepository.java`
  - 新建 `account/infrastructure/security/InProcessLoginFailureAdapter.java`
  - 新建 `account/infrastructure/persistence/` 下的 `JpaSessions.java`、`SessionRepositoryImpl.java`、`JpaAuditLogs.java`、`AuditLogRepositoryImpl.java`
  - 新建迁移 `V0003__create_sessions.sql`、`V0004__create_audit_logs.sql`
  - 新建测试支撑 `support/TestClock.java`、`support/TestClockConfig.java`、`support/TestClients.java`、`support/TestAccounts.java`
  - 测试 `account/domain/SessionTest.java`、`SessionTokenTest.java`、`account/infrastructure/security/InProcessLoginFailureAdapterTest.java`、`account/SessionsAndAuditLogsMigrationTest.java`
- **产出的接口**：

```java
public record SessionToken(String value, byte[] hash) {
  public static SessionToken generate(SecureRandom random);            // 32 个字节；value 是 base64url、不带填充（43 个字符）
  public static Optional<SessionToken> fromCookie(String cookieValue); // 解码后不是恰好 32 个字节就返回 empty
  // hash 是 value 的 UTF-8 字节的 SHA-256
}

@Entity @Table(name = "sessions")
public class Session {
  public static final Duration LIFETIME = Duration.ofDays(30);
  public static final Duration EXTEND_INTERVAL = Duration.ofMinutes(1);
  public static Session issue(UUID id, UUID userId, byte[] tokenHash, String ipAddress, String userAgent, Instant now);
  // ipAddress 可空；userAgent 可空、超过 255 个字符截断；expiresAt = now 加 30 天
  public boolean isUsableAt(Instant now);      // 没撤销且没过期
  public boolean shouldExtend(Instant now);    // 距 lastUsedAt 满 1 分钟
  public void revoke(Instant now);
  // 只读：getId()、getUserId()、getTokenHash()、getCreatedAt()、getLastUsedAt()、getExpiresAt()、
  //       getRevokedAt()、getIpAddress()、getUserAgent()
}

@Entity @Table(name = "audit_logs")
public class AuditLog {
  public static AuditLog record(UUID id, UUID userId, AuditAction action, String target,
      AuditResult result, String ipAddress, Instant at);   // userId、ipAddress 可空
}
public enum AuditAction { LOGIN_SUCCESS, LOGIN_FAILURE, LOGOUT, PASSWORD_CHANGE, PASSWORD_RESET_BY_OPERATOR }
public enum AuditResult { SUCCESS, FAILURE }

public interface LoginFailureGateway {
  void recordFailure(String username, Instant now);   // 第 5 次起锁定 15 分钟
  boolean isLocked(String username, Instant now);
}
public interface SessionRepository {
  Session save(Session session);
  Optional<Session> findByTokenHash(byte[] tokenHash);
  List<Session> findUsableByUserId(UUID userId, Instant now);   // 没撤销且没过期，按 lastUsedAt 倒序
  Optional<Session> findByIdAndUserId(UUID id, UUID userId);
  int revokeAllByUserId(UUID userId, Instant at);
  int revokeOthers(UUID userId, UUID keepSessionId, Instant at);
  int touch(UUID sessionId, Instant now);   // 一条 UPDATE：last_used_at = now、expires_at = now 加 30 天，
                                            // 条件 id = ? AND last_used_at <= now 减 1 分钟；返回影响的行数
  int deleteEndedBefore(Instant threshold); // expires_at 或 revoked_at 早于 threshold 的
}
public interface AuditLogRepository {
  AuditLog save(AuditLog log);
  int deleteCreatedBefore(Instant threshold);
}
```

  迁移照技术设计 3.2 节的 `sessions`（`token_hash bytea` 唯一，`user_id`、`expires_at` 带索引）和 `audit_logs`（`action`、`result` 加 `CHECK`，`user_id`、`created_at` 带索引）。

  测试支撑：
  - `TestClock` 是可以拨动的 `Clock`，`TestClockConfig` 是 `@TestConfiguration`，用 `@Primary` 换掉应用里的 `Clock`；需要控制时间的集成测试类写 `@Import(TestClockConfig.class)`。初始时间是 `2026-06-01T00:00:00Z`，`@AfterEach` 调 `TestClock.reset()`。用法：`TestClock.set(instant)`、`TestClock.advance(duration)`。
  - `TestClients.clientIp()` 每次调用返回一个没用过的地址（`198.18.x.y`，来自一个原子计数器）；`TestClients.fixedIp(int n)` 返回 `203.0.113.n`；`TestClients.withIp(HttpRequest.Builder, String ip)` 设 `X-Forwarded-For`。
  - `TestAccounts.create(String username)` 返回 `TestAccount(UUID userId, String username, String password, String token, UUID sessionId)`：直接用仓储造一个用户和一个可用的会话，密码是 `Correct-horse-<随机>`，地址是 `TestClients.clientIp()`。另有重载 `create(String username, boolean passwordChangeRequired)`：为真时用 `resetPasswordByOperator` 标上必须先改密码（Task 5 的测试要用）。

- **要写的测试**：
  - `SessionTokenTest`（ACC-U14 的一部分）：`generates43CharUrlSafeValueAndSha256Hash`、`rejectsMalformedCookieValues`（表驱动：空串、含 `+`、解码后 31 个字节、200 个字符的乱码）。
  - `SessionTest`（ACC-U14 到 ACC-U16）：`storesHashNotToken`（ACC-U14）「聚合里只有散列值」、`isUsableOnlyWhenNotRevokedAndNotExpired`（ACC-U15）、`revokedSessionIsNotUsable`（ACC-U15）、`extendsOnlyAfterOneMinute`（ACC-U16，`shouldExtend(T0 加 30 秒)` 是 false，`shouldExtend(T0 加 60 秒)` 是 true）。
  - `InProcessLoginFailureAdapterTest`（ACC-U17、ACC-U18）：`locksUnknownUsernameAfterFiveFailures`、`oneUsernameDoesNotAffectAnother`、`evictsOldestWhenTableIsFull`（上限 1 万个：记入 10001 个后，第 1 个没有锁定，第 10001 个在）。
  - `SessionsAndAuditLogsMigrationTest`（`@IntegrationTest`，ACC-D07、ACC-D11、ACC-D12 的这两张表）：`tokenHashIsUnique`「散列值重复被拒绝」、`sessionRepositoryRoundTripsAndQueries`（保存、按散列值读回、`findUsableByUserId` 不含已撤销的、`revokeOthers` 留下指定的那个、`touch` 满 1 分钟才更新且把过期时间推到 30 天后、`deleteEndedBefore` 只删早于阈值的）、`auditLogsAreAppendOnlyThroughRepository`（只有 `save` 和按时间删除）。
- **怎么验证**：`./gradlew test --tests '*account*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写单元测试（`SessionTokenTest`、`SessionTest`、`InProcessLoginFailureAdapterTest`），跑，确认失败
  - [ ] 实现 `SessionToken`、`Session`、`InProcessLoginFailureAdapter`，跑到通过
  - [ ] 写 `SessionsAndAuditLogsMigrationTest` 和三个测试支撑类，跑，确认失败
  - [ ] 实现 `AuditLog`、仓储、两条迁移，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增会话、审计日志和测试用的时钟与账号`

### Task 4：跨站请求伪造的过滤器

- **改哪些文件**：
  - 修改 `config/SecurityConfig.java`、`config/WebConfig.java`
  - 测试 `shared/api/SameOriginRequestFilterTest.java`
- **用到的接口**：`RestApiErrorWriter.write(response, status, code, message, details)`、`GlobalErrorCode.FORBIDDEN`
- **产出的接口**：`public class SameOriginRequestFilter extends OncePerRequestFilter`，是 `shared/api` 里的一个 `@Component`（安全设计 3.2 节，决策 04），只管 `POST`、`PUT`、`PATCH`、`DELETE`：
  1. 有 `Sec-Fetch-Site`：值是 `same-origin` 或 `none` 放行，其余 403。
  2. 没有：有 `Origin` 时要求它等于请求自己的协议、主机、端口；没有 `Origin` 时放行。
  3. 过了前两关再看内容类型：带了 `Content-Type` 时媒体类型必须是 `application/json`（忽略参数），否则 403。
  4. 拒绝时 `errorWriter.write(response, HttpStatus.FORBIDDEN, GlobalErrorCode.FORBIDDEN.code(), "请求不是来自本站", List.of())`，不往下传。

  `SecurityConfig` 用 `@Qualifier("sameOriginRequestFilter") OncePerRequestFilter` 拿到它，`addFilterBefore` 到 `UsernamePasswordAuthenticationFilter` 之前。`WebConfig` 里给每个进安全链的过滤器建一个 `FilterRegistrationBean` 并 `setEnabled(false)`，免得它又作为 Servlet 的过滤器被自动注册一遍。

- **要写的测试**（独立环境的 MockMvc，加这个过滤器和一个对各方法都返回 200 的测试 Controller）：
  - `SameOriginRequestFilterTest`（SEC-I01 到 SEC-I04）：`crossSiteStateChangingRequestsAreRejected`（表驱动：`Sec-Fetch-Site` 是 `cross-site`、`same-site`，方法 `POST`、`PUT`、`PATCH`、`DELETE`，断言 403、正文 `code` 是 `FORBIDDEN`、没有到 Controller）、`getRequestsAreNotChecked`、`originIsComparedWhenFetchSiteAbsent`（同源 200、`https://evil.example` 403、不带 `Origin` 200）、`nonJsonContentTypesAreRejected`（`text/plain`、`application/x-www-form-urlencoded`、`multipart/form-data` 是 403）、`jsonWithCharsetIsAccepted`、`requestWithoutContentTypeIsAccepted`。
- **怎么验证**：`./gradlew test --tests '*SameOriginRequestFilterTest'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（现有的 `ApiEndpointsIntegrationTest` 仍然通过）。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 实现过滤器，装配进 `SecurityConfig`，在 `WebConfig` 里关掉它的自动注册
  - [ ] 跑到通过，再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增跨站请求伪造的过滤器`

### Task 5：会话的认证、当前用户、安全配置

- **改哪些文件**：
  - 新建 `shared/api/CurrentUser.java`、`shared/api/CurrentUserArgumentResolver.java`
  - 新建 `account/infrastructure/security/SessionAuthenticationFilter.java`、`PasswordChangeRequiredFilter.java`
  - 新建 `account/application/SessionService.java`（这个任务只用到 `touch`）
  - 新建 `account/api/SessionCookies.java`
  - 修改 `config/SecurityConfig.java`、`config/WebConfig.java`、`src/main/resources/application.yml`
  - 测试 `account/SessionAuthenticationIntegrationTest.java`、`account/api/SessionCookiesTest.java`
- **用到的接口**：`SessionRepository.findByTokenHash`、`SessionRepository.touch`、`Session.isUsableAt`、`Session.shouldExtend`、`SessionToken.fromCookie`、`AccountErrorCode.ACC_PASSWORD_CHANGE_REQUIRED`、`RestApiErrorWriter.write`、`TestAccounts`、`TestClock`
- **产出的接口**：

```java
public record CurrentUser(UUID userId, UUID sessionId, boolean passwordChangeRequired) {}

@Service
public class SessionService {
  @Transactional public int touch(UUID sessionId, Instant now);   // 调 SessionRepository.touch
}

public final class SessionCookies {
  public static final String NAME = "ffm_session";
  public static void set(HttpServletResponse response, String token, boolean secure);
  // ffm_session=令牌; HttpOnly; SameSite=Lax; Path=/; Max-Age=2592000；secure 为真时加 Secure
  public static void clear(HttpServletResponse response);          // 同名、Max-Age=0
}
```

  `SessionAuthenticationFilter`（决策 01）：从 Cookie 取令牌，`fromCookie` 失败或会话不可用就什么都不放，交给后面的授权返回 401。认证通过时构造 `UsernamePasswordAuthenticationToken.authenticated(new CurrentUser(...), null, List.of())`，放进安全上下文，并用 `RequestAttributeSecurityContextRepository.saveContext` 显式保存（Spring Security 7 默认要求显式保存）。会话 `shouldExtend(now)` 且 `touch` 影响了一行时，用 Cookie 里原来的令牌再调一次 `SessionCookies.set` 续期。

  `PasswordChangeRequiredFilter` 排在认证之后：认证结果的 `passwordChangeRequired` 为真，而请求不是 `GET /api/v1/users/me`、`PUT /api/v1/users/me/password`、`POST /api/v1/auth/logout` 之一时，由过滤器自己写出 403：`errorWriter.write(response, HttpStatus.FORBIDDEN, AccountErrorCode.ACC_PASSWORD_CHANGE_REQUIRED.code(), "请先修改密码", List.of())`，不往下传。它排在 `ExceptionTranslationFilter` 的上游，抛异常没人接，所以不能靠拒绝处理器。

  `SecurityConfig` 的授权规则改成：健康检查和 `/api/v1/auth/register`、`/api/v1/auth/login`、`/api/v1/auth/logout` 公开；`local` 配置下 `/v3/api-docs/**` 公开；其余都要认证。过滤链的顺序是 `RateLimitFilter`（Task 6 加）、`SameOriginRequestFilter`、`SessionAuthenticationFilter`、`PasswordChangeRequiredFilter`。`application.yml` 加 `server.forward-headers-strategy: native`。不另配 `server.tomcat.remoteip.internal-proxies`：Tomcat 11 默认信任的内网地址包含 10、172.16 到 172.31、192.168 三段和环回地址，Docker 编排的网段在其中（2026-12-26 对照 tomcat-embed-core 11.0.30 核实过）；这一点由 E2E-10 在整套环境上盯着（Task 20）。`WebConfig` 注册 `CurrentUserArgumentResolver`（参数类型是 `CurrentUser` 时从认证结果的 principal 取）。

- **要写的测试**：
  - `SessionCookiesTest`：`setsExpectedAttributes`「Cookie 的名字和属性正确」、`addsSecureOnlyOverHttps`、`clearingExpiresTheCookie`。
  - `SessionAuthenticationIntegrationTest`（`@IntegrationTest`，`@Import(TestClockConfig.class)`；用 `/v3/api-docs` 当需要登录的地址，`/api/v1/test/**` 不行，它被测试的配置放行了）：
    - `validCookieAuthenticates`「带有效会话的 Cookie 能访问要登录的接口」（ACC-I01 的一部分）
    - `malformedTokensGet401Not500`「畸形的令牌是 401」（ACC-I55，表驱动，断言状态码、`code` 是 `UNAUTHORIZED`、日志里没有令牌）
    - `revokedOrExpiredSessionGets401`「撤销或过期的会话是 401」
    - `mustChangePasswordAllowsOnlyThreeEndpoints`「必须先改密码时只放行三个接口」（ACC-I43 的一部分：访问 `/v3/api-docs` 是 403，`code` 是 `ACC_PASSWORD_CHANGE_REQUIRED`）
    - `sessionIsExtendedAtMostOnceAMinute`「满一分钟才顺延」（ACC-D04：`TestClock.advance(1 分钟)` 后再请求，`sessions` 的 `last_used_at` 是新时间、`expires_at` 是它加 30 天，响应带续期的 `Set-Cookie`；不满一分钟时不带）
    - `forwardedProtoMakesCookieSecure`「请求头说是 HTTPS 时 Cookie 带 Secure」（`TestClock.advance(1 分钟)` 后带 `X-Forwarded-Proto: https` 请求，断言 `Set-Cookie` 含 `Secure`）。

  客户端的地址从 `X-Forwarded-For` 还原这件事，在 Task 10 的 `limitsArePerClientAddress` 里验（限流按还原后的地址计）。
- **怎么验证**：`./gradlew test --tests '*SessionAuthenticationIntegrationTest' --tests '*SessionCookiesTest'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`ApiEndpointsIntegrationTest` 里“没有登录返回 401”等用例仍然通过）。
- **步骤**：
  - [ ] 写 `SessionCookiesTest` 和集成测试，跑，确认失败
  - [ ] 实现 `CurrentUser`、两个过滤器、`SessionService.touch`、`SessionCookies`，改 `SecurityConfig`、`WebConfig` 和配置
  - [ ] 跑到通过，再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增会话认证、当前用户和必须先改密码的拦截`

### Task 6：限流

- **改哪些文件**：
  - 新建 `account/infrastructure/ratelimit/` 下的 `InProcessRateLimiter.java`、`RateLimitProperties.java`、`RateLimitFilter.java`
  - 修改 `config/SecurityConfig.java`、`config/WebConfig.java`、`config/AccountConfig.java`、`src/main/resources/application.yml`
  - 测试 `account/infrastructure/ratelimit/InProcessRateLimiterTest.java`、`RateLimitFilterTest.java`
- **用到的接口**：`RestApiErrorWriter.write`、`GlobalErrorCode.RATE_LIMITED`、`TestClock`
- **产出的接口**：

```java
public final class InProcessRateLimiter {
  public InProcessRateLimiter(int maxPerWindow, Duration window, Clock clock, int maxKeys);
  public boolean tryAcquire(String clientAddress);      // 固定窗口：从这个地址的第一次请求起算一个窗口
  public Duration retryAfter(String clientAddress);     // 窗口还剩多久，向上取整到秒，至少 1 秒
}
// 键多了（超过 maxKeys，取 1 万）淘汰最久没用的；窗口过期的键清掉

@ConfigurationProperties("app.security.rate-limit")
public record RateLimitProperties(int loginPerMinute, int registerPerMinute) {}

public class RateLimitFilter extends OncePerRequestFilter {
  public RateLimitFilter(InProcessRateLimiter loginLimiter, InProcessRateLimiter registerLimiter,
      RestApiErrorWriter errorWriter);
}
// 只管 POST /api/v1/auth/login 和 POST /api/v1/auth/register；地址取 request.getRemoteAddr()。
// 超限时设 Retry-After（秒数），再写 429、RATE_LIMITED、"请求太频繁，请稍后再试"
```

  `application.yml` 加 `app.security.rate-limit`（登录每分钟 20，注册每分钟 5）。`AccountConfig` 上加 `@EnableConfigurationProperties(RateLimitProperties.class)`；两个限流器和 `RateLimitFilter` 都是 `AccountConfig` 里的 `@Bean`，按 `RateLimitProperties` 的两个数构造。`SecurityConfig` 把 `RateLimitFilter` 放到过滤链的最前面；`WebConfig` 里照 Task 4 的做法关掉它的自动注册，否则同一个请求会被限两遍。

- **要写的测试**：
  - `InProcessRateLimiterTest`（ACC-I22 到 ACC-I24 的规则，用 `TestClock`）：`allowsUpToLimitPerWindow`「窗口内到上限为止都放行」、`windowStartsAtFirstRequest`「窗口从第一次请求起算，过了重新计数」（第一次请求后拨 61 秒，又放行）、`addressesAreIndependent`、`evictsLeastRecentlyUsedKeysWhenFull`。
  - `RateLimitFilterTest`（独立环境的 MockMvc，两个映射到登录和注册路径的测试 Controller）：`registerIsLimitedToFivePerMinute`（ACC-I10）、`loginIsLimitedToTwentyPerMinute`（ACC-I22）、`limitResponseHasRetryAfterAndEnvelope`（SEC-I07：`Retry-After` 是 1 到 60 的整数，正文 `code` 是 `RATE_LIMITED`、有 `requestId`）、`otherPathsAreNotLimited`。
  - 接口层的 ACC-I23、ACC-I24 并进 Task 10 的 `LoginIntegrationTest`。
- **怎么验证**：`./gradlew test --tests '*ratelimit*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `InProcessRateLimiterTest`，跑，确认失败
  - [ ] 实现 `InProcessRateLimiter`，跑到通过
  - [ ] 写 `RateLimitFilterTest`，跑，确认失败
  - [ ] 实现配置类、过滤器和装配，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增注册和登录的进程内限流`

### Task 7：账本与权限矩阵

- **改哪些文件**：
  - 新建 `ledger/domain/` 下的 `Ledger.java`、`EnabledCurrency.java`、`LedgerType.java`、`LedgerStatus.java`、`LedgerRole.java`、`LedgerPermission.java`、`LedgerRepository.java`、`exception/LedgerAccessDeniedException.java`
  - 新建 `ledger/domain/service/PermissionMatrixDomainService.java`
  - 新建 `ledger/infrastructure/persistence/` 下的 `JpaLedgers.java`、`JpaEnabledCurrencies.java`、`LedgerRepositoryImpl.java`
  - 修改 `config/DomainConfig.java`（装配 `PermissionMatrixDomainService`）
  - 新建迁移 `V0005__create_currencies.sql`、`V0006__create_ledgers.sql`
  - 测试 `ledger/domain/LedgerTest.java`、`ledger/domain/service/PermissionMatrixDomainServiceTest.java`、`ledger/LedgersMigrationTest.java`
- **用到的接口**：`UuidV7Generator.next()`、`Clock`、`GlobalErrorCode.FORBIDDEN`
- **产出的接口**：

```java
@Entity @Table(name = "ledgers")
public class Ledger {
  public static Ledger createPersonal(UUID id, UUID enabledCurrencyId, UUID ownerUserId, UUID createdBy, Instant now);
  // 名称“我的账本”、图标 "default"、本位币和启用的币种都是 "CNY"、状态 ACTIVE
  // 不变量：个人账本必须有归属用户、归属家庭为空，家庭账本相反；本位币必须在启用的币种里（LGR-U02）
  // 只读：getId()、getType()、getName()、getIcon()、getBaseCurrency()、getEnabledCurrencies()（Set<String>）、
  //       getStatus()、getOwnerUserId()（Optional<UUID>）、getFamilyId()（Optional<UUID>）、getCreatedBy()
}
public enum LedgerType { PERSONAL, FAMILY, SAMPLE }
public enum LedgerStatus { ACTIVE, DELETED }
public enum LedgerRole { OWNER, ADMIN, MEMBER, READ_ONLY }
public enum LedgerPermission {
  READ, RECORD_TRANSACTION, MODIFY_TRANSACTION, MANAGE_ACCOUNT, MANAGE_CATEGORY, MANAGE_ASSET,
  MANAGE_PLAN, IMPORT_EXPORT, VIEW_REPORT, MANAGE_MEMBER_PROFILE, MANAGE_LEDGER_SETTINGS
}

// 同上：不加 @Service，在 DomainConfig 里用 @Bean 装配
public class PermissionMatrixDomainService {
  public boolean allows(LedgerType type, LedgerRole role, LedgerPermission permission);
}

public interface LedgerRepository {
  Ledger save(Ledger ledger);
  Optional<Ledger> findById(UUID id);
  List<Ledger> findByOwnerUserId(UUID ownerUserId);   // 只取状态 ACTIVE 的
}
```

  `allows` 的取值逐格照 GR-05，列依次是个人账本的所有者、家庭账本的 `OWNER` 和 `ADMIN`、家庭账本的 `MEMBER`、家庭账本的 `READ_ONLY`：

  | 权限 | 个人账本的所有者 | 家庭账本 OWNER、ADMIN | 家庭账本 MEMBER | 家庭账本 READ_ONLY |
  |---|---|---|---|---|
  | `READ` | true | true | true | true |
  | `RECORD_TRANSACTION`、`MODIFY_TRANSACTION`、`MANAGE_ACCOUNT`、`MANAGE_CATEGORY`、`MANAGE_ASSET`、`MANAGE_PLAN`、`IMPORT_EXPORT` | true | true | true | false |
  | `VIEW_REPORT` | true | true | true | true |
  | `MANAGE_MEMBER_PROFILE` | false | true | true | false |
  | `MANAGE_LEDGER_SETTINGS` | true | true | false | false |

  个人账本的其它角色一律 false（GR-02），`role` 为 null 时一律 false。

  迁移照技术设计 3.2 节：`currencies` 预置人民币一行（`ON CONFLICT DO NOTHING`），`ledgers`、`ledger_currencies`、`ledger_selections` 三张表在 `V0006` 里建（`ledger_selections` 的实体到 Task 9 才有），带条件的两个唯一索引、`CHECK`、外键和索引都按设计。

- **要写的测试**：
  - `LedgerTest`（LGR-U01、LGR-U02）：`createPersonalHasDefaults`「个人账本的默认值」、`ownerOrFamilyIsRequiredByType`「个人账本必须有归属用户，家庭账本必须有归属家庭」、`baseCurrencyMustBeEnabled`「本位币必须在启用的币种里」。
  - `PermissionMatrixDomainServiceTest`（LGR-U03）：`matchesGr05CellByCell`「逐格等于 GR-05」（表驱动，上面的表每格一行）、`personalLedgerIsClosedToEveryOtherRole`「个人账本对别的角色一律不可以」（`ADMIN`、`MEMBER`、`READ_ONLY`、null 各一行）、`nullRoleNeverAllows`。
  - `LedgersMigrationTest`（`@IntegrationTest`；ACC-D10、ACC-D11、ACC-D12、LGR-D03、LGR-D04、LGR-D08、LGR-D11）：`cnyIsSeeded`「预置了人民币一行」（`CNY`、`156`、人民币、2、`¥`）、`oneActivePersonalLedgerPerUser`「每个用户最多一个正常的个人账本」（用 `JdbcTemplate` 插第二个被拒绝；把第一个改成 `DELETED` 后能插）、`oneActiveFamilyLedgerPerFamily`「每个家庭最多一个正常的家庭账本」、`ownerOrFamilyCheckIsEnforced`「账本类型的约束生效」、`duplicateEnabledCurrencyIsRejected`「同一个账本不能重复启用一个币种」、`foreignKeyColumnsAreIndexed`「外键列都有索引」（查 `pg_indexes`，对照技术设计 3.2 节给这三张表起的名字）、`repositoryRoundTripsLedger`「保存后读回，启用的币种跟着回来」。
- **怎么验证**：`./gradlew test --tests '*ledger*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `LedgerTest` 和 `PermissionMatrixDomainServiceTest`，跑，确认失败
  - [ ] 实现领域模型和领域服务，跑到通过
  - [ ] 写 `LedgersMigrationTest`，跑，确认失败
  - [ ] 实现仓储、两条迁移，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增账本聚合和权限矩阵`

### Task 8：预置分类和复制

- **改哪些文件**：
  - 新建 `bookkeeping/domain/` 下的 `Category.java`、`CategoryTemplate.java`、`CategoryType.java`、`CategoryStatus.java`、`CategoryRepository.java`、`CategoryTemplateRepository.java`
  - 新建 `bookkeeping/application/CategorySetupService.java`
  - 新建 `bookkeeping/infrastructure/persistence/` 下的 `JpaCategories.java`、`JpaCategoryTemplates.java`、`CategoryRepositoryImpl.java`、`CategoryTemplateRepositoryImpl.java`
  - 新建迁移 `V0007__create_category_templates.sql`、`V0008__create_categories.sql`
  - 修改 `src/main/resources/application.yml`：`spring.jpa.properties.hibernate.jdbc.batch_size: 50`、`order_inserts: true`
  - 测试 `bookkeeping/CategoryTemplateSeedTest.java`、`bookkeeping/application/CategorySetupServiceTest.java`、`bookkeeping/CategoriesMigrationTest.java`，测试资源 `services/api/src/test/resources/bookkeeping/expected-preset-categories.csv`
- **用到的接口**：`UuidV7Generator.next()`、`Clock`
- **产出的接口**：

```java
public enum CategoryType { INCOME, EXPENSE }
public enum CategoryStatus { ACTIVE, HIDDEN }
@Entity @Table(name = "category_templates")
public class CategoryTemplate { /* 标识、类型、名称、两个标记、排序；只有只读的 getter */ }

public record CategoryTemplateView(
    CategoryType type, String name, boolean passiveIncome, boolean principalFlow, int sortOrder) {}

@Entity @Table(name = "categories")
public class Category {
  public static Category copyOfTemplate(UUID id, UUID ledgerId, CategoryTemplateView template);
  // 一级分类、is_preset 为真、状态 ACTIVE、created_by 为空
}

public interface CategoryTemplateRepository { List<CategoryTemplateView> findAllOrdered(); }  // 按类型、排序
public interface CategoryRepository {
  List<Category> saveAll(List<Category> categories);
  List<Category> findAllByLedgerId(UUID ledgerId);
}

@Service
public class CategorySetupService {
  @Transactional public void copyPresetCategories(UUID ledgerId);
  // 读出 53 行种子，逐行生成标识，一次 saveAll；BR-09 由调用方的事务保证
}
```

  `V0007` 建 `category_templates` 并用 `INSERT … ON CONFLICT (type, name) DO NOTHING` 写入功能规格总览 5.1 节的两张表：收入 24 行、支出 29 行，`sort_order` 按表里的顺序从 1 起；被动收入 7 行（利息收入、租金收入、年金领取、保单分红、养老金、其他投资收益、投资转回）；本金往来收入 6 行（投资转回、公积金提取、收回借款、借入款项、贷款放款、资产处置回款）、支出 5 行（投资转入、借出款、归还借款、购置资产、公积金养老金缴存）。`V0008` 建 `categories`，列、复合外键、带 `COALESCE` 的唯一索引、`CHECK` 和索引照技术设计 3.2 节。

  `expected-preset-categories.csv` 的四列是 `type,name,passive,principal`，内容照总览 5.1 节逐行抄（和迁移各抄一遍，互为核对）。

- **要写的测试**：
  - `CategoryTemplateSeedTest`（`@IntegrationTest`，ACC-D09）：`seedMatchesOverview`「种子表的 53 行和总览 5.1 节一致」（逐行对照 CSV：类型、名称、两个标记；收入 24、支出 29）。
  - `CategorySetupServiceTest`（LGR-U06，仓储用替身）：`copiesAllTemplatesInOneBatchWithFreshIds`「一次批量写入 53 行，标识都是新的」（`saveAll` 恰好调用一次，53 行，标识非空且互不相同，`ledgerId` 是传入的，预置标记为真、创建人为空，其余字段和种子一致）。
  - `CategoriesMigrationTest`（`@IntegrationTest`；LGR-D05、LGR-D06、LGR-D07，以及 `categories` 的索引检查）：`parentMustBeInSameLedger`「父分类不能跨账本」（复合外键）、`nameIsUniqueWithinLedgerTypeAndParent`「同一账本、同一类型、同一父分类下不重名」（另一个父分类下、另一个账本下同名可以）、`passiveIncomeOnlyForIncome`「支出分类不能标被动收入」、`foreignKeyColumnsAreIndexed`「外键列都有索引」、`deletingReferencedRowsIsRefused`（LGR-D10：删掉被账本引用的币种 `CNY`、删掉有会话的用户，都被外键拒绝）、`allMigrationsApplyInOrder`（ACC-D08：`flyway_schema_history` 里 `0001` 到 `0008` 都是 true）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `CategorySetupServiceTest` 和测试资源里的 CSV，跑，确认失败
  - [ ] 实现领域模型和 `CategorySetupService`，跑到通过
  - [ ] 写 `CategoryTemplateSeedTest` 和 `CategoriesMigrationTest`，跑，确认失败
  - [ ] 写两条迁移、仓储的实现和批量的配置，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增预置分类的种子表和复制`

### Task 9：账本的应用服务和接口

- **改哪些文件**：
  - 新建 `ledger/application/` 下的 `LedgerService.java`、`LedgerAccessService.java`、`LedgerSelectionService.java`、`dto/LedgerResponse.java`、`dto/LedgerListResponse.java`、`dto/CurrentLedgerResponse.java`
  - 新建 `ledger/domain/` 下的 `LedgerSelection.java`、`LedgerSelectionRepository.java`
  - 新建 `ledger/infrastructure/persistence/` 下的 `JpaLedgerSelections.java`、`LedgerSelectionRepositoryImpl.java`
  - 新建 `ledger/api/LedgerController.java`、`account/api/UserController.java`（这个任务里 `UserController` 只有“当前账本”一个接口，Task 11 再加两个）
  - 修改测试支撑 `support/TestAccounts.java`
  - 测试 `ledger/application/LedgerAccessServiceTest.java`、`LedgerSelectionServiceTest.java`、`ledger/LedgerEndpointsIntegrationTest.java`
- **用到的接口**：`LedgerRepository`、`PermissionMatrixDomainService.allows`、`CategorySetupService.copyPresetCategories`、`CurrentUser`、`TestAccounts`
- **产出的接口**：

```java
public record LedgerResponse(UUID id, String name, LedgerType type, String icon, String baseCurrency,
    List<String> enabledCurrencies, LedgerStatus status, Instant createdAt) {}
public record LedgerListResponse(UUID currentLedgerId, List<LedgerResponse> items) {}
public record CurrentLedgerResponse(UUID currentLedgerId) {}

@Service
public class LedgerService {
  @Transactional public LedgerResponse createPersonalLedger(UUID ownerUserId, Instant now);
  // 建账本，调 CategorySetupService.copyPresetCategories；创建人是 ownerUserId
  @Transactional(readOnly = true) public LedgerResponse getLedger(UUID ledgerId);            // 不判权限
  @Transactional(readOnly = true) public List<LedgerResponse> listOwnedLedgers(UUID ownerUserId);
}

@Service
public class LedgerAccessService {
  @Transactional(readOnly = true)
  public void requireAccess(UUID userId, UUID ledgerId, LedgerPermission permission);
  // 账本不存在、没有角色、角色不够，三种情况抛同一个 LedgerAccessDeniedException（FORBIDDEN，说明“没有权限做这个操作”）
  @Transactional(readOnly = true) public Optional<LedgerRole> roleOf(UUID userId, UUID ledgerId);
  // 个人账本和示例账本的所有者是 OWNER；这次别的情况都是 empty
}

@Entity @Table(name = "ledger_selections")
public class LedgerSelection { public static LedgerSelection of(UUID id, UUID userId, UUID ledgerId); }

@Service
public class LedgerSelectionService {
  @Transactional public UUID select(UUID userId, UUID ledgerId);          // 先 requireAccess(userId, ledgerId, READ)
  @Transactional(readOnly = true) public UUID current(UUID userId);
  // 没记下，或记下的账本现在访问不了：返回个人的账本
}
```

  两个 Controller 的三个接口，都用 `CurrentUser current` 取当前用户（按参数的类型解析，没有注解）。前两个在 `LedgerController`，第三个在 `UserController`：

  | 方法 | 路径 | 做什么 | 成功时 |
  |---|---|---|---|
  | `GET` | `/api/v1/ledgers` | 列出自己的账本，`currentLedgerId` 取 `LedgerSelectionService.current` | 200 `LedgerListResponse` |
  | `GET` | `/api/v1/ledgers/{ledgerId}` | `requireAccess(current.userId, ledgerId, READ)` 后 `getLedger` | 200 `LedgerResponse` |
  | `PUT` | `/api/v1/users/me/current-ledger`（`consumes = application/json`） | `select` | 200 `CurrentLedgerResponse` |

  `TestAccounts.create` 的两个重载都在造账号时顺带建个人账本（调 `LedgerService.createPersonalLedger`）；返回的 `TestAccount` 多一个字段 `UUID ledgerId`。

- **要写的测试**：
  - `LedgerAccessServiceTest`（LGR-U05，仓储用替身）：`ownerPasses`、`othersLedgerAndUnknownLedgerRaiseTheSameException`「别人的账本和不存在抛同一个异常，说明也一样」、`insufficientPermissionRaises`、`unknownLedgerHasNoRole`。
  - `LedgerSelectionServiceTest`（LGR-U04）：`fallsBackToPersonalLedgerWhenSelectionIsInaccessible`「记下的账本访问不了时退回个人账本」、`remembersSelectedLedger`。
  - `LedgerEndpointsIntegrationTest`（`@IntegrationTest`，数据用 `TestAccounts`）：
    - `ledgersRequireLogin`（LGR-I01）、`newUserSeesOnlyThePersonalLedger`（LGR-I02）、`ledgersListOmitsOtherUsersLedgers`（LGR-I03）、`mustChangePasswordBlocksLedgerList`（LGR-I04）
    - `ledgerDetailRequiresLogin`（LGR-I05）、`ownerReadsOwnLedger`（LGR-I06）、`othersLedgerIs403WithoutData`（LGR-I07：正文只有 `code`、`message`、`details`、`requestId`）、`unknownLedgerLooksLikeOthersLedger`（LGR-I08）、`mustChangePasswordBlocksLedgerDetail`（LGR-I09）
    - `currentLedgerRequiresLogin`（LGR-I10）、`selectionIsRememberedAcrossSessions`（LGR-I11：选完退出，换新会话登录，`currentLedgerId` 仍是它）、`selectingOthersLedgerIs403`（LGR-I12）、`selectingUnknownLedgerIs403`（LGR-I13）、`selectingTwiceKeepsOneRow`（LGR-I14）、`mustChangePasswordBlocksSelection`（LGR-I15）、`crossSiteOrNonJsonSelectionIs403`（LGR-I16）、`ledgerCreateUpdateDeleteAreNotAllowed`（LGR-I17：405）、`selectionIsUniquePerUser`（LGR-D09：给同一个用户插第二行 `ledger_selections` 被唯一约束拒绝）
    - 这时还没有登录的接口，测试里的“登录”就是直接用 `TestAccounts` 造出来的会话；“换新会话”是给同一个用户再造一个会话。
- **怎么验证**：`./gradlew test --tests '*ledger*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写两个单元测试，跑，确认失败
  - [ ] 实现 `LedgerAccessService`、`LedgerSelection` 和它的仓储、`LedgerSelectionService`，跑到通过
  - [ ] 写 `LedgerEndpointsIntegrationTest`，跑，确认失败
  - [ ] 实现 `LedgerService`、三个接口和 `TestAccounts` 的扩展，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增账本的列表、详情和当前账本的接口`

### Task 10：注册、登录、退出

- **改哪些文件**：
  - 新建 `account/application/` 下的 `AuthService.java`、`UserService.java`、`AuditLogService.java`、`ClientInfo.java`、`dto/` 下的 `RegisterRequest.java`、`LoginRequest.java`、`UserResponse.java`、`LoginResult.java`、`EmptyResponse.java`
  - 修改 `account/application/SessionService.java`、`account/infrastructure/security/InProcessLoginFailureAdapter.java`（`LoginFailureGateway` 多一个方法）、`account/domain/LoginFailureGateway.java`
  - 新建 `account/api/AuthController.java`
  - 修改 `shared/api/GlobalExceptionHandler.java`（格式的校验码，见下面）、`config/SecurityConfig.java`、`src/main/resources/application.yml`、`application-test.yml`、测试支撑 `support/IntegrationTest.java`、`support/TestAccounts.java`
  - 测试 `account/application/AuthServiceTest.java`、`account/RegistrationIntegrationTest.java`、`LoginIntegrationTest.java`、`LogoutIntegrationTest.java`
- **用到的接口**：`User`、`UserRepository`、`PasswordPolicyDomainService.validate`、`PasswordHashGateway`、`Session.issue`、`SessionToken.generate`、`SessionRepository`、`AuditLog.record`、`LedgerService.createPersonalLedger`、`SessionCookies`、`TestClients`、`TestClock`
- **产出的接口**：

```java
public record RegisterRequest(
    @NotBlank String inviteCode,
    @NotBlank @Size(min = 3, max = 32) @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]*$") String username,
    // @Pattern 只管字符，长度由 @Size 管：长度不对报 SIZE、字符不对报 INVALID_FORMAT（ACC-I04 的两个码分开）
    @NotBlank @Size(max = 200) String password,     // 长度 8 到 64 按码点数由 PasswordPolicyDomainService 验
    @Size(max = 20) String nickname) {}
public record LoginRequest(@NotBlank String username, @NotBlank @Size(max = 200) String password) {}
public record UserResponse(UUID id, String username, String nickname, boolean mustChangePassword, Instant createdAt) {}
public record ClientInfo(String ipAddress, String userAgent) {}      // 都可空
public record LoginResult(UserResponse user, String tokenValue) {}   // 领域对象不出应用层，令牌的值用字符串交给 Controller

@Service
public class AuditLogService {
  @Transactional public void recordLoginSuccess(UUID userId, String username, ClientInfo client, Instant now);
  @Transactional public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now);
  @Transactional public void recordLogout(UUID userId, String username, ClientInfo client, Instant now);
  @Transactional public void recordPasswordChange(UUID userId, String username, AuditResult result, ClientInfo client, Instant now);
  @Transactional public void recordPasswordResetByOperator(UUID userId, String username, Instant now);
}

@Service
public class UserService {
  @Transactional public LoginResult register(Username username, String passwordHash, String nickname, ClientInfo client, Instant now);
  // 保存用户 → LedgerService.createPersonalLedger → SessionService.issue → 审计“登录成功”；注册就是登录（安全设计 3.3）
  @Transactional public void recordLoginFailure(UUID userId, String username, ClientInfo client, Instant now);
  // userId 非空时给用户记一次失败并保存；审计“登录失败”
  @Transactional public LoginResult recordLoginSuccess(UUID userId, ClientInfo client, Instant now);
  // 清零失败的计数、开会话、审计“登录成功”
}

@Service
public class SessionService {
  @Transactional public SessionToken issue(UUID userId, ClientInfo client, Instant now);
  // 没有“必须先改密码”的参数：这个标记不存进会话，认证时按用户当前的状态取（SessionAuthenticationFilter）
  @Transactional public void revoke(UUID sessionId, UUID userId, Instant now);   // 不是自己的或不存在时什么都不做
  @Transactional public int touch(UUID sessionId, Instant now);
}

@Service
public class AuthService {
  public UserResponse register(RegisterRequest request, ClientInfo client);
  public LoginResult login(LoginRequest request, ClientInfo client);
  public void logout(UUID userId, UUID sessionId, ClientInfo client);
  // 标识由 Controller 从认证结果里拆出来传：应用层不依赖 ..api.. 的 CurrentUser，它里面也没有用户名
}
```

  `LoginFailureGateway` 加 `Duration remainingLock(String username, Instant now)`（没锁定时是 `Duration.ZERO`）。

  `AuthService.register` 的顺序（都不在事务里，直到最后一步）：邀请码用 `MessageDigest.isEqual` 做恒定时间的比较，不对抛 `InviteCodeInvalidException`；`PasswordPolicyDomainService.validate`；先查一次用户名，已被占用抛 `UsernameTakenException`；`PasswordHashGateway.hash`；调 `UserService.register`，捕到 `DataIntegrityViolationException` 时抛 `UsernameTakenException`（并发注册靠唯一约束兜底，不报 500）。

  `AuthService.login` 的顺序：用户名格式不合法时当作不存在，只写一条“登录失败”的审计就抛 `InvalidCredentialsException`（不计数，免得乱填的字符串撑大表）；查到用户且在锁定期，抛 `AccountLockedException(remainingLock)` 并审计失败；用户名不存在而计数表里锁定了，同样处理；之后才在事务外校验口令（用户名不存在时对一个固定的假散列值校验一次，耗时一样）；不对就 `recordLoginFailure` 后抛 `InvalidCredentialsException`；对了 `recordLoginSuccess`。

  `AuthController`：

  | 方法 | 路径 | 成功时 |
  |---|---|---|
  | `POST` | `/api/v1/auth/register`（`consumes = application/json`） | 201，`UserResponse`，`SessionCookies.set(…, request.isSecure())` |
  | `POST` | `/api/v1/auth/login`（`consumes = application/json`） | 200，同上 |
  | `POST` | `/api/v1/auth/logout`（不声明 `consumes`，它没有正文） | 200，`EmptyResponse`（`{}`），`SessionCookies.clear` |

  `GlobalExceptionHandler` 改一处：约束名是 `Pattern` 时输出 `INVALID_FORMAT`（接口设计 5.1 节规定格式的错误是 `INVALID_FORMAT`，现在的做法只把约束名转成 `PATTERN`）。把“约束名到校验码”的映射抽成一个纯函数来测；现有的用例里如果有断言 `PATTERN` 的，改成 `INVALID_FORMAT`。

  `ClientInfo` 由 Controller 构造：`new ClientInfo(request.getRemoteAddr(), request.getHeader("User-Agent"))`。`SecurityConfig` 把注册和登录加进公开的路径。`application.yml` 加 `app.registration.invite-code: ${REGISTRATION_INVITE_CODE:local-dev-invite-code}`；`application-test.yml` 写 `app.registration.invite-code: ${REGISTRATION_INVITE_CODE}`（没有默认值，缺了启动就报错）；`@IntegrationTest` 加一条属性 `app.registration.invite-code=test-invite`。

- **要写的测试**：
  - `AuthServiceTest`（ACC-U19，全部用替身）：`unknownUsernameStillVerifiesAgainstDummyHash`「用户名不存在时也校验一次口令」（计数的替身恰好被调用 1 次，抛 `InvalidCredentialsException`）、`lockedAccountIsRejectedBeforePasswordCheck`、`wrongInviteCodeIsRejected`、`concurrentDuplicateIsTranslatedToUsernameTaken`（`UserService.register` 的替身抛 `DataIntegrityViolationException`）。
  - `GlobalExceptionHandlerTest`：`mapsPatternToInvalidFormat`「格式的校验失败输出 INVALID_FORMAT」（ACC-I04 的前提）。
  - `RegistrationIntegrationTest`（`@IntegrationTest`，`@Import(TestClockConfig.class)`）：`registerCreatesUserSessionLedgerAndCookie`（ACC-I01：201、正文的字段、`users.password_hash` 以 `$argon2id$` 开头、`sessions.token_hash` 是 32 字节、有一条“登录成功”）、`wrongInviteCodeIsRejectedAndRetryable`（ACC-I02）、`usernameIsTakenIgnoringCase`（ACC-I03）、`malformedUsernameFailsValidation`（ACC-I04）、`malformedPasswordFailsValidation`（ACC-I05）、`weakPasswordIsRejected`（ACC-I06）、`passwordEqualToUsernameIsRejected`（ACC-I07）、`passwordLengthCountsCodePoints`（ACC-I08）、`tooLongNicknameFailsValidation`（ACC-I09）、`registerIsLimitedToFivePerMinutePerAddress`（ACC-I10）、`nonJsonRegisterIs403`（ACC-I11）、`crossSiteRegisterIs403`（ACC-I12）、`unreadableBodyIs400`（ACC-I13）、`longUserAgentIsTruncatedAndIpv6IsStored`（ACC-I56）、`failedRegistrationLeavesNothingBehind`（ACC-I57：用 `@MockitoBean` 把 `CategorySetupService` 换成会抛异常的替身，断言 500、正文没有内部的细节、四张表里都没有这个用户）、`concurrentRegistrationsYieldOneCreated`（ACC-I58）、`passwordsNeverAppearInLogs`（ACC-I59，用 Logback 的 `ListAppender` 捕获）、`personalLedgerAndPresetCategoriesAreCreated`（LGR-D01、LGR-D02）。
  - `LoginIntegrationTest`（`@IntegrationTest`，`@Import(TestClockConfig.class)`）：`usernameIsCaseInsensitive`（ACC-I14）、`loginSetsCookieAndAuditsSuccess`（ACC-I15）、`unknownUsernameGivesGenericErrorAndAudits`（ACC-I16）、`wrongPasswordGivesSameErrorAsUnknownUsername`（ACC-I17）、`fiveFailuresLockEvenWithCorrectPassword`（ACC-I18）、`lockExpiresAfterFifteenMinutes`（ACC-I19）、`unknownUsernameLocksTheSameWay`（ACC-I20）、`successResetsFailureCount`（ACC-I21）、`loginIsLimitedToTwentyPerMinutePerAddress`（ACC-I22）、`limitsArePerClientAddress`（ACC-I23）、`limitWindowRestartsAfterSixtySeconds`（ACC-I24）、`tokenNeverAppearsInBodyOrLogs`（ACC-I25）、`crossSiteOrNonJsonLoginIs403`（ACC-I26）、`malformedLoginFailsValidation`（ACC-I61）、`unreadableLoginBodyIs400`（ACC-I62）、`invalidUsernameFormatIsGenericError`（ACC-I63）、`cookieHasExpectedNameAndAttributes`（SEC-I06）、`secureCookieOnlyOverHttps`（SEC-I05）
  - `LogoutIntegrationTest`（`@IntegrationTest`）：`logoutRevokesSessionClearsCookieAndAudits`（ACC-I27）、`logoutWithoutLoginIs200`（ACC-I28）、`logoutWithRevokedCookieIs200`（ACC-I29）。没有 `GET /api/v1/users/me` 之前，ACC-I27 里“再用原来的 Cookie 请求”先用 `/v3/api-docs`。
- **怎么验证**：`./gradlew test --tests '*account*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `AuthServiceTest`，跑，确认失败
  - [ ] 实现 `AuditLogService`、`UserService`、`SessionService` 的扩展、`AuthService`，跑到通过
  - [ ] 写三个集成测试，跑，确认失败
  - [ ] 实现 `AuthController`、DTO、配置的改动，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增注册、登录和退出的接口`

### Task 11：当前用户、修改密码、会话管理

- **改哪些文件**：
  - 新建 `account/api/SessionController.java`
  - 新建 `account/application/PasswordService.java`、`account/application/dto/ChangePasswordRequest.java`、`SessionResponse.java`
  - 修改 `account/api/UserController.java`（加两个接口）、`account/application/UserService.java`、`SessionService.java`
  - 测试 `account/application/PasswordServiceTest.java`、`account/UserEndpointsIntegrationTest.java`、`account/SessionEndpointsIntegrationTest.java`、`account/SecurityRulesIntegrationTest.java`
- **用到的接口**：`User.matches`、`User.changePassword`、`PasswordPolicyDomainService.validate`、`PasswordHashGateway`、`AuditLogService.recordPasswordChange`、`SessionRepository.revokeOthers`、`revokeAllByUserId`、`findUsableByUserId`、`findByIdAndUserId`、`CurrentUser`、`LedgerSelectionService.select`
- **产出的接口**：

```java
public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(max = 200) String newPassword) {}
public record SessionResponse(UUID id, Instant createdAt, Instant lastUsedAt, Instant expiresAt,
    String ipAddress, String userAgent, boolean isCurrent) {}
public record SessionListResponse(List<SessionResponse> items) {}

@Service
public class PasswordService {
  public UserResponse change(UUID userId, UUID currentSessionId, ChangePasswordRequest request, ClientInfo client);
  // 事务外：读用户 → user.matches(当前密码) → policy.validate(新密码, 用户名) → hash(新密码)。
  // 当前密码不对：审计“修改密码”失败，抛 WrongCurrentPasswordException。然后调 UserService.changePassword
}

// UserService 加：
  @Transactional public UserResponse changePassword(UUID userId, String newPasswordHash, UUID keepSessionId, ClientInfo client, Instant now);
  // 加载用户、changePassword、保存、SessionService.revokeOthers(留下 keepSessionId)、审计“修改密码”成功

// SessionService 加：
  @Transactional public int revokeOthers(UUID userId, UUID keepSessionId, Instant now);
  @Transactional(readOnly = true) public List<SessionResponse> listUsable(UUID userId, UUID currentSessionId, Instant now);
```

  | Controller | 方法 | 路径 | 做什么 | 成功时 |
  |---|---|---|---|---|
  | `UserController` | `GET` | `/api/v1/users/me` | 按当前用户读 | 200 `UserResponse` |
  | `UserController` | `PUT` | `/api/v1/users/me/password`（`consumes = application/json`） | `PasswordService.change` | 200 `UserResponse`（`mustChangePassword` 已是 false） |
  | `UserController` | `PUT` | `/api/v1/users/me/current-ledger`（`consumes = application/json`） | `LedgerSelectionService.select` | 200 `CurrentLedgerResponse` |
  | `SessionController` | `GET` | `/api/v1/auth/sessions` | `listUsable` | 200 `{ items: [...] }`（`SessionListResponse`） |
  | `SessionController` | `DELETE` | `/api/v1/auth/sessions/{sessionId}` | 按 `findByIdAndUserId` 查，没有就抛 `DomainException(GlobalErrorCode.NOT_FOUND, "会话不存在")`；有就 `revoke` | 204；结束的是当前会话时同时 `SessionCookies.clear` |

- **要写的测试**：
  - `PasswordServiceTest`（仓储和网关用替身）：`wrongCurrentPasswordIsRejectedBeforeHashingNew`「当前密码不对时不散列新密码，审计记失败」、`weakNewPasswordIsRejected`、`validChangeDelegatesToTransaction`。
  - `UserEndpointsIntegrationTest`（`@IntegrationTest`）：`meRequiresLogin`（ACC-I30）、`meReturnsCurrentUser`（ACC-I31）、`meShowsMustChangePassword`（ACC-I32）、`endedSessionGets401`（ACC-I33）、`passwordChangeRequiresLogin`（ACC-I34）、`tempPasswordUserCanChangePasswordAndIsNoLongerBlocked`（ACC-I35）、`wrongCurrentPasswordKeepsPassword`（ACC-I36）、`weakNewPasswordKeepsSessions`（ACC-I37）、`changeRevokesOtherSessionsKeepsCurrent`（ACC-I38）、`crossSiteOrNonJsonChangeIs403`（ACC-I39）、`expiredSessionGets401`（ACC-D05）。
  - `SessionEndpointsIntegrationTest`（`@IntegrationTest`）：`sessionsRequireLogin`（ACC-I40）、`listContainsOnlyOwnUsableSessions`（ACC-I41：每项恰好七个字段——`id`、`createdAt`、`lastUsedAt`、`expiresAt`、`ipAddress`、`userAgent`、`isCurrent`——`isCurrent` 为真的恰好一项）、`revokedSessionIsNotListed`（ACC-I42）、`mustChangePasswordBlocksSessionList`（ACC-I43）、`revokingRequiresLogin`（ACC-I44）、`revokingOtherSessionInvalidatesIt`（ACC-I45）、`revokingCurrentSessionActsAsLogout`（ACC-I46）、`revokingSomeoneElsesSessionIs404AndLeavesIt`（ACC-I47）、`revokingUnknownSessionIs404`（ACC-I48）、`mustChangePasswordBlocksRevoking`（ACC-I49）、`tempPasswordUserCanStillLogOut`（ACC-I60）。
  - `SecurityRulesIntegrationTest`（`@IntegrationTest`，对 `POST /api/v1/auth/logout`、`PUT /api/v1/users/me/password`、`DELETE /api/v1/auth/sessions/{id}` 各跑一遍）：`crossSiteAndSameSiteStateChangingRequestsAre403`（SEC-I01、ACC-I39、ACC-I50，同时验数据没变）、`originIsCheckedWhenFetchSiteIsAbsent`（SEC-I02）、`nonJsonContentTypesAre403`（SEC-I03）、`jsonWithCharsetIsAccepted`（SEC-I04）、`malformedTokenGets401`（ACC-I55 的接口层核对）。
- **怎么验证**：`./gradlew test --tests '*account*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `PasswordServiceTest`，跑，确认失败
  - [ ] 实现 `PasswordService`、`UserService.changePassword`、`SessionService` 的扩展，跑到通过
  - [ ] 写三个集成测试，跑，确认失败
  - [ ] 实现两个 Controller，挪当前账本的接口，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增修改密码和会话管理的接口`

### Task 12：运维命令重置密码

- **改哪些文件**：
  - 新建 `account/application/PasswordResetService.java`、`account/application/TempPasswordGenerator.java`
  - 修改 `account/application/UserService.java`、`SessionService.java`（加 `revokeAll`）、`FamilyFinanceApplication.java`、`src/main/resources/application.yml`
  - 新建 `config/OperatorCommandRunner.java`
  - 测试 `account/application/TempPasswordGeneratorTest.java`、`PasswordResetServiceTest.java`、`account/OperatorCommandIntegrationTest.java`
- **用到的接口**：`User.resetPasswordByOperator`、`UserRepository.findByUsername`、`PasswordHashGateway.hash`、`SessionRepository.revokeAllByUserId`、`AuditLogService.recordPasswordResetByOperator`、`TestAccounts`
- **产出的接口**：

```java
public final class TempPasswordGenerator { public String generate(SecureRandom random); }
// 16 位，字符集是去掉 O、l、I 的字母和去掉 0、1 的数字

@Service
public class PasswordResetService { public String reset(String username); }
// 返回临时密码的明文，只给运维命令打印。事务外生成和散列，事务内调 UserService.applyOperatorReset

// UserService 加：
  @Transactional public void applyOperatorReset(UUID userId, String tempPasswordHash, Instant now);
  // resetPasswordByOperator、保存、SessionService.revokeAll、审计“运维命令重置密码”
// SessionService 加：
  @Transactional public int revokeAll(UUID userId, Instant now);

public class OperatorCommandRunner implements ApplicationRunner, ExitCodeGenerator {
  // app.command 为空：什么都不做。是 reset-password：调 PasswordResetService.reset(app.command.username)，
  // 标准输出恰好两行：“用户名：<用户名>”和“临时密码：<明文>”，冒号是全角的（持续集成靠第二行取值）。
  // 别的值抛 IllegalArgumentException
}
```

  `application.yml` 加 `app.command: ""` 和 `app.command.username: ""`。`FamilyFinanceApplication.main` 在 `SpringApplication.run` 之后：`app.command` 非空时 `System.exit(SpringApplication.exit(context))`；抛出异常时把说明打到标准错误、`System.exit(1)`。

- **要写的测试**：
  - `TempPasswordGeneratorTest`：`generatesSixteenCharsFromAllowedAlphabet`「16 位，不含 0、O、1、l、I」、`twoGenerationsDiffer`。
  - `PasswordResetServiceTest`（ACC-U20，替身）：`resetsRevokesAllSessionsAndAudits`「换成临时密码、撤销全部会话、写一条地址为空的审计」、`otherUsersSessionsAreUntouched`、`unknownUsernameThrows`。
  - `OperatorCommandIntegrationTest`（`@IntegrationTest`；在测试进程里用 `SpringApplicationBuilder(FamilyFinanceApplication.class).web(WebApplicationType.NONE)` 再起一个上下文，带上 Testcontainers 的数据源属性和 `app.registration.invite-code=test-invite`（激活的是 test 配置，这一项没有默认值），捕获标准输出）：`printsTempPasswordAndExitsCleanly`（ACC-I52）、`unknownUsernameFailsWithNonZeroExit`（ACC-I53）、`noCommandStartsNothing`（ACC-I54：`app.command` 为空时 runner 不调服务）、`resetMakesOldSessionsAndPasswordUseless`（ACC-I51）、`auditTrailCoversEveryAction`（ACC-D01：依次登录成功、登录失败、退出、修改密码成功和失败、运维命令重置密码，每次之后 `audit_logs` 最新一行的用户、动作、对象、结果、地址都符合）。
- **怎么验证**：`./gradlew test --tests '*OperatorCommand*' --tests '*PasswordReset*' --tests '*TempPassword*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `TempPasswordGeneratorTest` 和 `PasswordResetServiceTest`，跑，确认失败
  - [ ] 实现 `TempPasswordGenerator`、`PasswordResetService`、`UserService` 和 `SessionService` 的扩展，跑到通过
  - [ ] 写 `OperatorCommandIntegrationTest`，跑，确认失败
  - [ ] 实现 `OperatorCommandRunner` 和 `main` 的改动，跑到通过；再跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增重置密码的运维命令`

### Task 13：定时清理

- **改哪些文件**：
  - 新建 `config/SchedulingConfig.java`、`account/application/AccountMaintenanceJobs.java`
  - 修改 `account/application/AuditLogService.java`、`SessionService.java`、`src/main/resources/application.yml`
  - 测试 `account/application/AccountMaintenanceJobsTest.java`、`account/MaintenanceIntegrationTest.java`
- **产出的接口**：

```java
@Configuration(proxyBeanMethods = false) @EnableScheduling
public class SchedulingConfig {
  @Bean(name = "taskScheduler") ThreadPoolTaskScheduler taskScheduler();   // 线程池 2（GR-26）
}

@Service
public class AccountMaintenanceJobs {
  @Scheduled(cron = "0 17 3 * * *", zone = "Asia/Shanghai") public void purgeAuditLogs();    // 删 12 个月前的
  @Scheduled(cron = "0 43 3 * * *", zone = "Asia/Shanghai") public void purgeEndedSessions(); // 删结束超过 7 天的
}
// AuditLogService 加 @Transactional public int purgeExpired(Instant now)；
// SessionService 加 @Transactional public int purgeEnded(Instant now)；
// 两个天数放在 app.retention.audit-log-days（365）、app.retention.ended-session-days（7）
```

- **要写的测试**：
  - `AccountMaintenanceJobsTest`（服务用替身）：`auditPurgeUsesTwelveMonths`「审计日志删 12 个月前的」（传入的时间是 `now` 减 365 天）、`sessionPurgeUsesSevenDays`「会话删结束超过 7 天的」、`jobsRunAtNightInShanghai`「两个任务在凌晨执行，时区是上海」（反射读 `@Scheduled` 的 `zone` 都是 `Asia/Shanghai`）。
  - `MaintenanceIntegrationTest`（`@IntegrationTest`，`@Import(TestClockConfig.class)`；用 `JdbcTemplate` 造数据）：`auditLogsOlderThanTwelveMonthsAreDeleted`（ACC-D02）、`endedSessionsOlderThanSevenDaysAreDeleted`（ACC-D03）。
- **怎么验证**：`./gradlew test --tests '*Maintenance*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过。
- **步骤**：
  - [ ] 写 `AccountMaintenanceJobsTest`，跑，确认失败
  - [ ] 实现 `SchedulingConfig`、`AccountMaintenanceJobs` 和两个清理方法，跑到通过
  - [ ] 写 `MaintenanceIntegrationTest`，跑，确认失败，补实现到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增审计日志和会话的定时清理`

### Task 14：OpenAPI 的契约、依赖锁定和漏洞扫描

- **改哪些文件**：
  - 修改 `services/api/src/main/java/…/config/OpenApiConfig.java`、`src/main/resources/application.yml`、`services/api/build.gradle.kts`、`.github/workflows/ci.yml`（只改接口服务这个任务）
  - 新建 `services/api/gradle.lockfile`（生成）、`services/api/openapi.json`（生成）、`services/api/osv-scanner.toml`、`scripts/check-vulns.py`、`scripts/tests/test_check_vulns.py`
  - 测试 `shared/api/OpenApiContractTest.java`、测试支撑 `shared/api/OpenApiFile.java`
- **产出的接口**：

```java
// OpenApiConfig 的静态初始化里：SpringDocUtils.getConfig().replaceWithSchema(BigDecimal.class, new StringSchema());
// application.yml：springdoc.writer-with-order-by-keys: true

// build.gradle.kts
// 给三个配置打开依赖锁定（决策 10）。activateDependencyLocking() 在 resolutionStrategy 上，
// dependencyLocking { } 块里没有它
configurations.matching { it.name in listOf("annotationProcessor", "compileClasspath", "runtimeClasspath") }
    .configureEach { resolutionStrategy.activateDependencyLocking() }
tasks.register<Test>("exportOpenApi") {   // 只跑 OpenApiContractTest，带系统属性 app.openapi.export=true
  testClassesDirs = sourceSets.test.get().output.classesDirs
  classpath = sourceSets.test.get().runtimeClasspath
  useJUnitPlatform()
  systemProperty("app.openapi.export", "true")
  filter { includeTestsMatching("*.OpenApiContractTest") }
}
```

  测试支撑 `OpenApiFile`：读 `services/api/openapi.json`，把两份文档都解析成 JSON、按键排序之后比较，返回第一处不同的路径（写成 `static Optional<String> firstDifference(String expectedJson, String actualJson)`）；读文件用相对于工作目录的路径 `openapi.json`（测试的工作目录是 `services/api`）。

  `scripts/check-vulns.py`（只用标准库）：用法 `python3 scripts/check-vulns.py <osv 的 JSON>`。逐条漏洞取严重程度：先看公告自带的评级（`database_specific.severity`），没有就看 CVSS 的向量（`severity[].score`），按 CVSS 3 的公式算出基础分，7.0 及以上算高危、9.0 及以上算危急；两样都没有的打印出来提醒。有高危或危急时逐条打印编号和评级，退出码是 1；否则 0。`services/api/osv-scanner.toml` 是 OSV-Scanner 的忽略清单（`[[IgnoredVulns]]` 带编号、理由、到期时间），这次是空的，只留说明和示例的注释。`ci.yml` 的接口服务任务在 `check` 之后加三步：用 `google/osv-scanner-action/osv-scanner-action@v2.8.1` 扫 `services/api/gradle.lockfile` 输出 JSON（参数的写法以这个 action 的说明为准）；运行 `python3 scripts/check-vulns.py`；运行 `python3 -m unittest discover -s scripts/tests`。

- **要写的测试**：
  - `OpenApiContractTest`（`@IntegrationTest`）：`exportedFileMatchesGeneratedDocs`（API-C01：带 `TestAccounts` 的会话取 `/v3/api-docs`，解析成 JSON 后按键排序，和 `services/api/openapi.json` 比较；系统属性 `app.openapi.export` 为真时改成写文件）、`detectsDrift`（API-C02：把生成的文档改动一处后比较，能报出不同，说明里有“运行 ./gradlew exportOpenApi”）、`documentsFeatureEndpoints`（10 个接口的路径和方法都在）。
  - `scripts/tests/test_check_vulns.py`（`unittest`）：`high_vulnerability_fails`（CI-C01）、`only_medium_and_low_pass`（CI-C02）、`missing_severity_is_reported_but_passes`（CI-C03）、`cvss_vector_is_scored`（CI-C04：向量 `AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H` 算出 9.8，按危急拦截）。
- **怎么验证**：`./gradlew check --write-locks` 生成 `gradle.lockfile`，再跑 `./gradlew check` 两次都通过；`./gradlew exportOpenApi` 生成 `services/api/openapi.json`，再跑 `./gradlew test --tests '*OpenApiContractTest'` 通过；`python3 -m unittest discover -s scripts/tests` 输出 `OK`。
- **步骤**：
  - [ ] 写 `OpenApiContractTest` 和 `OpenApiFile`，跑 `./gradlew test --tests '*OpenApiContractTest'`，确认失败
  - [ ] 改 `OpenApiConfig` 和 `application.yml`，加 `exportOpenApi` 任务，运行它导出 `services/api/openapi.json`，跑到通过；提交：`feat(api): 导出 OpenAPI 文件并加契约测试`
  - [ ] 打开依赖锁定，`./gradlew check --write-locks` 生成 `gradle.lockfile`，再跑一遍 `./gradlew check` 确认锁文件被校验；提交：`build(api): 锁定依赖的版本`
  - [ ] 写 `test_check_vulns.py`，跑，确认失败；实现 `check-vulns.py`，加 `osv-scanner.toml`，改 `ci.yml` 的接口服务任务，跑到通过；跑 `./gradlew spotlessApply check`；提交：`ci: 接口服务的依赖漏洞扫描`

### Task 15：前端的选型落地

- **改哪些文件**：
  - 修改 `apps/web/package.json`、`pnpm-lock.yaml`、`eslint.config.mjs`、`.prettierignore`、`src/app/layout.tsx`、`vitest.setup.ts`
  - 新建 `apps/web/openapi-ts.config.ts`、`src/proxy.ts`、`src/lib/antd-theme.tsx`、`src/lib/providers.tsx`，生成的 `src/lib/api/types.gen.ts`
  - 测试 `apps/web/src/proxy.test.ts`、`src/lib/eslint-rules.test.ts`
- **用到的接口**：`services/api/openapi.json`（Task 14 导出）
- **产出的接口**：

```ts
// package.json 的依赖（版本写死，不带 ^）：
//   antd 6.7.5、@ant-design/nextjs-registry 1.3.0、@ant-design/cssinjs 2.2.0、
//   @tanstack/react-query 5.108.10、decimal.js 10.6.0；开发依赖 @hey-api/openapi-ts 0.99.0。
//   不装 @types/decimal.js：npm 上那个是废弃的空壳包，decimal.js 自带类型
// scripts 加："gen:api": "openapi-ts"；"gen:api:check": "openapi-ts && test -z \"$(git status --porcelain --untracked-files=all -- src/lib/api)\""
// openapi-ts.config.ts
export default defineConfig({
  input: "../../services/api/openapi.json",   // 相对 apps/web
  output: "src/lib/api",                       // 只接受目录；只启用类型的插件时产出目录下的 types.gen.ts
  plugins: ["@hey-api/typescript"],
});
```

  - `src/app/layout.tsx`：`export const dynamic = "force-dynamic"`；`<AntdRegistry><Providers>{children}</Providers></AntdRegistry>`；主题在 `src/lib/antd-theme.tsx` 里用 `ConfigProvider` 的 token 定（品牌色、圆角、字体），`ConfigProvider` 放在 `Providers` 里。
  - `src/lib/providers.tsx`（`"use client"`）：`QueryClientProvider`，`QueryClient` 用 `useState` 创建，默认不重试、不在窗口获得焦点时重取、`staleTime` 和 `gcTime` 都是 0，不接持久化的插件。
  - `src/proxy.ts`：每个请求生成一个 nonce（`crypto.randomUUID()` 的 base64），放进**请求头** `x-nonce` 和 `Content-Security-Policy`（Next.js 从请求头里取 nonce 给自己的脚本加），再把请求的路径放进请求头 `x-pathname`（Task 16 的登录保护用）。策略是 `default-src 'self'; script-src 'self' 'nonce-<值>' 'strict-dynamic'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`，开发模式下 `script-src` 另加 `'unsafe-eval'`。同一份策略还要写进**响应头**的 `Content-Security-Policy`（浏览器只看响应头；请求头里那一份是给 Next.js 给自己的脚本加 nonce 用的）。`config.matcher` 排除 `/api/*` 和 `/_next/static/*`（决策 08）。
  - `eslint.config.mjs`：对 `src/**` 加 `no-restricted-globals`，禁用 `localStorage`、`sessionStorage`、`indexedDB`（安全与隐私规范第 5 章第 5 条）；全局忽略 `src/lib/api/types.gen.ts`。`.prettierignore` 也加上它。
  - `vitest.setup.ts`：补 `window.matchMedia` 的最小实现（Ant Design 的组件在 jsdom 里要用）。
- **要写的测试**：
  - `proxy.test.ts`（WEB-U16）：`setsDifferentNoncePerRequest`「两次请求的 `x-nonce` 不同」、`cspUsesNonceAndKeepsInlineStyles`「策略里脚本用 nonce 加 strict-dynamic，样式保留内联，没有 frame」、`devModeAddsUnsafeEval`「开发模式下多一个 unsafe-eval」、`passesPathnameToServerComponents`「请求头里有当前的路径」。
  - `eslint-rules.test.ts`（WEB-U15）：用 ESLint 的 `lintText` 对配置跑两段源码：`flagsBrowserStorage`「引用 `localStorage`、`sessionStorage`、`indexedDB` 的代码报错」、`allowsOrdinaryCode`。
- **怎么验证**：在 `apps/web` 下 `pnpm install`、`pnpm gen:api` 生成 `src/lib/api/types.gen.ts`（确认 `src/lib/api` 下只多了这一个文件）；`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build` 全部通过；`pnpm audit --audit-level high --registry=https://registry.npmjs.org` 没有高危。
- **步骤**：
  - [ ] 安装依赖，写 `openapi-ts.config.ts`，跑 `pnpm gen:api`
  - [ ] 写两个测试，跑 `pnpm exec vitest run src/proxy.test.ts src/lib/eslint-rules.test.ts`，确认失败
  - [ ] 实现 `proxy.ts`、ESLint 的规则、`antd-theme.tsx`、`providers.tsx`，改根布局和 `vitest.setup.ts`，跑到通过
  - [ ] 跑 `pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`
  - [ ] 提交：`feat(web): 引入 Ant Design、TanStack Query 和逐请求的 CSP`

### Task 16：前端的登录态和各功能的接口调用

- **改哪些文件**：
  - 新建 `apps/web/src/lib/auth.ts`、`src/lib/routing.ts`、`src/lib/api-errors.ts`
  - 新建 `src/features/auth/api.ts`、`src/features/account-settings/api.ts`、`src/features/ledger/api.ts`
  - 测试 `src/lib/auth.test.ts`、`src/lib/routing.test.ts`、`src/lib/api-errors.test.ts`
- **用到的接口**：`serverRequest<T>(path, options)`、`apiClient.get/post/put/delete`、`ApiError`（`code`、`details`、`message`）、`components["schemas"]["UserResponse"]` 等生成的类型
- **产出的接口**：

```ts
// src/lib/routing.ts
export function safeNextPath(next: string | null | undefined, fallback = "/"): string;
// 只接受以单个 "/" 开头的站内路径；"//" 开头的、路径里任何位置出现反斜杠或
// 控制字符（C0、DEL、C1）的、绝对地址、别的都返回 fallback（反斜杠浏览器按斜杠解析，
// 控制字符可用于响应头注入，两类都拦）

// src/lib/auth.ts
export async function getCurrentUser(): Promise<UserResponse | null>;
// 用 serverRequest 取 /users/me；ApiError 是 UNAUTHORIZED 时返回 null；
// 是 ACC_PASSWORD_CHANGE_REQUIRED 时 redirect 到 /change-password?next=<当前的路径>（决策 11）
export async function requireUser(): Promise<UserResponse>;
// getCurrentUser() 为 null 时 redirect 到 /login?next=<当前的路径>。
// 用户的 mustChangePassword 为真、而当前的路径不是 /change-password 时，redirect 到 /change-password?next=<当前的路径>
// （GET /users/me 对这类用户是放行的，所以判断依据是用户对象里的这个字段，不是 403）。当前的路径读请求头 x-pathname

// src/lib/api-errors.ts
export function fieldErrorsOf(error: ApiError): Record<string, string>;  // details 按 field 落成 { 字段: 说明 }
export function formErrorOf(error: ApiError): string | undefined;        // details 为空时给 message，否则 undefined

// src/features/<功能>/api.ts：类型从 types.gen.ts 具名导入的薄封装，参数和返回值都标类型
// auth:        register(body): Promise<UserResponse>, login(body): Promise<UserResponse>,
//              logout(): Promise<void>            // 不带正文：apiClient.post("/auth/logout", undefined)
// account-settings: changePassword(body): Promise<UserResponse>,
//              fetchSessions(): Promise<SessionListResponse>,
//              revokeSession(sessionId): Promise<void>   // 拼进路径前 encodeURIComponent 一次
// ledger:      fetchLedgers(): Promise<LedgerListResponse>,
//              selectCurrentLedger(ledgerId): Promise<CurrentLedgerResponse>
```

- **要写的测试**（`vi.mock("@/lib/api-client")` 和 `vi.mock("next/navigation")`）：
  - `routing.test.ts`：`acceptsSiteRelativePaths`「站内的相对路径原样返回」、`rejectsExternalAndProtocolRelative`「绝对地址、`//host`、`/\host`、没有斜杠的都回退到默认页」；反斜杠和控制字符各有两条用例：路径的任何位置出现都回退。
  - `auth.test.ts`（WEB-U14）：`redirectsToLoginWithNextWhenUnauthorized`「401 时重定向到登录页并带上当前的路径」、`redirectsToChangePasswordWhenRequired`「用户必须先改密码、而当前不是改密码页时，重定向到改密码页」（`mustChangePassword` 为真）、`letsChangePasswordPageThrough`「在改密码页上不重定向」、`returnsUserWhenAuthenticated`。
  - `api-errors.test.ts`：`mapsDetailsByField`「字段级的错误按 field 落下」、`givesFormLevelMessageWhenNoDetails`。
- **怎么验证**：`pnpm exec vitest run src/lib` 通过；`pnpm format && pnpm lint && pnpm typecheck && pnpm test` 通过。
- **步骤**：
  - [ ] 写三个测试文件，跑 `pnpm exec vitest run src/lib`，确认失败
  - [ ] 实现 `routing.ts`、`auth.ts`、`api-errors.ts` 和三个功能的 `api.ts`，跑到通过
  - [ ] 跑 `pnpm format && pnpm lint && pnpm typecheck && pnpm test`
  - [ ] 提交：`feat(web): 新增登录态、站内跳转和错误到表单的映射`

### Task 17：登录、注册、忘记密码

- **改哪些文件**：
  - 新建 `apps/web/src/app/(public)/layout.tsx`、`src/app/(public)/login/page.tsx`、`src/app/(public)/register/page.tsx`、`src/app/(public)/forgot-password/page.tsx`
  - 新建 `src/components/PublicLayout.tsx`（公开页面和改密码页共用）、`src/features/auth/components/` 下的 `LoginForm.tsx`、`RegisterForm.tsx`、`ForgotPasswordForm.tsx`
  - 测试 `src/features/auth/components/LoginForm.test.tsx`、`RegisterForm.test.tsx`、`ForgotPasswordForm.test.tsx`
- **用到的接口**：`features/auth/api.ts`、`safeNextPath`、`fieldErrorsOf`、`formErrorOf`、`SystemStatus`（放进公开页面的页脚）
- **产出的接口**：

```tsx
// 三个 page.tsx 都是服务端组件：读 searchParams.next，渲染对应的表单；各自导出 metadata，标题依次是“登录”“注册”“忘记密码”。
// (public)/layout.tsx：居中的卡片，不带导航；页脚是 <SystemStatus />（原来首页上的那个组件挪到这里）。
export function LoginForm({ next }: { next: string });              // "use client"
export function RegisterForm();                                     // "use client"
export function ForgotPasswordForm();                               // "use client"
```

  表单都用 Ant Design 的 `Form`，校验规则和规格的输入字段一致。提交期间按钮禁用（`loading`）。失败时：有 `details` 的用 `form.setFields(Object.entries(fieldErrorsOf(error)).map(...))` 落到输入框下；`formErrorOf(error)` 有值时在表单上方用 `Alert` 显示。登录成功 `router.replace(safeNextPath(next))` 再 `router.refresh()`；注册成功 `router.replace("/")` 再 `router.refresh()`。忘记密码不请求接口，提交后显示“这个账号还没有绑定手机号，请联系产品负责人（搭建这个系统的人）重置”。

- **要写的测试**（接口模块用 `vi.mock`，`userEvent` 操作，按用户看到的文字断言）：
  - `LoginForm.test.tsx`：`showsMessagesForEmptyFields`（WEB-U01）「用户名和密码都空着点登录，各有一句提示，没有发请求」、`showsGenericErrorAboveForm`（WEB-U02）「接口返回 ACC_INVALID_CREDENTIALS 时表单上方显示说明，可以重新提交」、`redirectsToNextPathOnlyWhenSiteRelative`（WEB-U03）。
  - `RegisterForm.test.tsx`：`disablesSubmitWhilePending`（WEB-U04）「提交期间按钮禁用，只发一个请求」、`putsFieldErrorsUnderInputs`（WEB-U05）「字段级的错误显示在对应的输入框下」、`showsBusinessErrorAboveForm`（WEB-U06）「ACC_USERNAME_TAKEN 显示在表单上方」、`rejectsMismatchedPasswordConfirmation`（WEB-U07）「两次密码不一致就提示，不发请求」。
  - `ForgotPasswordForm.test.tsx`：`showsOperatorHintWithoutCallingApi`（WEB-U08）。
- **怎么验证**：`pnpm exec vitest run src/features/auth` 通过；`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build` 通过。
- **步骤**：
  - [ ] 写三个组件的测试，跑，确认失败
  - [ ] 实现 `PublicLayout`、三个表单和三个路由，跑到通过
  - [ ] 跑 `pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`
  - [ ] 提交：`feat(web): 新增登录、注册和忘记密码页`

### Task 18：应用外壳、首页、改密码页

- **改哪些文件**：
  - 删除 `apps/web/src/app/page.tsx`；新建 `src/app/(app)/layout.tsx`、`src/app/(app)/page.tsx`、`src/app/(app)/change-password/page.tsx`
  - 新建 `src/features/app-shell/components/AppShell.tsx`、`UserMenu.tsx`、`NoLedger.tsx`、`current-ledger.tsx`（上下文）
  - 测试 `src/app/(app)/layout.test.tsx`
  - 新建 `src/features/ledger/components/LedgerOverview.tsx`
  - 新建 `src/features/account-settings/components/ChangePasswordForm.tsx`
  - 测试 `src/features/app-shell/components/AppShell.test.tsx`、`UserMenu.test.tsx`、`src/features/ledger/components/LedgerOverview.test.tsx`、`src/features/account-settings/components/ChangePasswordForm.test.tsx`
- **用到的接口**：`requireUser()`、`serverRequest`（取 `/ledgers`）、`features/auth/api.ts` 的 `logout`、`safeNextPath`、`formErrorOf`
- **产出的接口**：

```tsx
// (app)/layout.tsx（服务端组件）：
//   const user = await requireUser();
//   user.mustChangePassword 为真时只可能是 /change-password：不带外壳，渲染 <PublicLayout>{children}</PublicLayout>
//   否则用 serverRequest 取 /ledgers：
//     - 取到 ACC_PASSWORD_CHANGE_REQUIRED（兜底）：redirect 到 /change-password
//     - items 为空（不应该发生，设计 4.3 节）：渲染 <NoLedger user={user} />，显示说明和“退出登录”
//     - 其余：<AppShell user={user} ledger={当前账本}>{children}</AppShell>
export function NoLedger(props: { user: UserResponse });   // "use client"，带退出的按钮
export function AppShell(props: { user: UserResponse; ledger: LedgerResponse; children: ReactNode });  // "use client"
// 页头：产品名、导航（首页、设置）、账本的名称（只有一个账本时只显示名称）、用户菜单（设置、退出登录）。
// 用 current-ledger.tsx 的 Context 把当前账本交给页面里的客户端组件
export function UserMenu(props: { user: UserResponse });     // "use client"；退出：logout() 成功后 router.replace("/login")
export function LedgerOverview();                            // "use client"；从上下文取账本
export function ChangePasswordForm(props: { next: string });  // "use client"
// 成功后 router.replace(safeNextPath(next)) 再 router.refresh()；失败时表单上方显示接口的说明
```

  首页显示当前账本的名称、类型的中文（个人账本）、本位币（人民币），以及“还没有资金账户，请先添加资金账户”的提示；这个 feature 没有添加资金账户的接口，所以不放入口。改密码页顶上是一条 `Alert`：说明这个账号的密码被重置过，要先改密码才能继续使用；下面是 `ChangePasswordForm`。

- **要写的测试**：
  - `AppShell.test.tsx`：`showsProductMenuAndLedgerName`「页头有产品名、首页、设置和账本的名称」、`providesLedgerToChildren`。
  - `UserMenu.test.tsx`：`logoutCallsApiAndGoesToLogin`「点退出登录会调接口并回到登录页」。
  - `layout.test.tsx`（`vi.mock` 掉 `requireUser` 和 `serverRequest`）：`rendersChangePasswordPageWithoutShell`（WEB-U17）「必须先改密码的用户在改密码页上看到表单，没有导航，也没有去取账本」、`showsExplanationAndLogoutWhenThereIsNoLedger`（WEB-U18）「没有账本时显示说明和退出的入口」、`redirectsWhenLedgersRequirePasswordChange`「取账本被要求先改密码时重定向」、`wrapsPagesInAppShellOtherwise`。
  - `LedgerOverview.test.tsx`：`showsLedgerSummaryAndAccountHint`（WEB-U09）「显示账本的名称、类型、本位币和先添加资金账户的提示，没有添加的入口」。
  - `ChangePasswordForm.test.tsx`：`requiresAllThreeFields`「当前密码、新密码、确认密码都必填」、`goesToNextPathAfterSuccess`（WEB-U13）「成功后回到 next 指的页面」、`showsApiMessageOnWrongCurrentPassword`「接口返回 ACC_WRONG_CURRENT_PASSWORD 时在表单上方显示说明」（WEB-U12 的前半，设置页的用法在 Task 19 验）。
- **怎么验证**：`pnpm exec vitest run src/features src/app` 通过；`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build` 通过。
- **步骤**：
  - [ ] 写组件和布局的测试，跑，确认失败
  - [ ] 实现 `current-ledger.tsx`、`AppShell`、`UserMenu`、`NoLedger`、`LedgerOverview`、`ChangePasswordForm`、三个路由和布局，删除旧的首页，跑到通过
  - [ ] 跑 `pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`
  - [ ] 提交：`feat(web): 新增应用外壳、首页和改密码页`

### Task 19：账号安全页

- **改哪些文件**：
  - 新建 `apps/web/src/app/(app)/settings/account/page.tsx`
  - 新建 `src/features/account-settings/components/SessionList.tsx`、`ChangePasswordSection.tsx`（设置页是服务端组件，成功后的回调传不进去，表单包在这个客户端组件里）
  - 测试 `src/features/account-settings/components/SessionList.test.tsx`、`ChangePasswordSection.test.tsx`
- **用到的接口**：`requireUser()`、`fetchSessions`、`revokeSession`、`ChangePasswordForm`、TanStack Query 的 `useQuery` 和 `useQueryClient`
- **产出的接口**：

```tsx
export function SessionList();   // "use client"；useQuery({ queryKey: ["sessions"], queryFn: fetchSessions })
// 列表是语义化的 ul/li，外面套 antd 的 Flex（antd 6.7.5 的 List 已标记弃用，每次渲染出警告，
// 会话只有几项也用不上虚拟列表）：每项显示登录时间、最近使用、地址、客户端；isCurrent 为真的带“当前设备”的标记，
// 按钮是“退出登录”（点了调 revokeSession 后 router.replace("/login")）；其余的按钮是“结束会话”，
// 外面套 Popconfirm 确认。成功后 queryClient.invalidateQueries({ queryKey: ["sessions"] }) 并提示
```

  `settings/account/page.tsx` 是服务端组件：`requireUser()`，渲染标题“账号安全”（包进客户端组件 `AccountSettingsHeading`，antd 6 的模块都标了 `"use client"`，服务端组件不能对 `Typography.Title` 取属性）、`SessionList` 和 `ChangePasswordForm`（`next` 是当前的路径，改完留在这一页并提示“已修改，其它设备需要重新登录”）。

- **要写的测试**（包一层 `QueryClientProvider`，接口模块用 `vi.mock`）：
  - `SessionList.test.tsx`：`listsSessionsWithDetailsAndMarksCurrent`（WEB-U10）「两项都显示登录时间、最近使用、地址、客户端；当前的有标记，按钮是退出登录，另一项是结束会话」、`revokingRefetchesTheList`（WEB-U11）「结束会话后列表重新取数，那一项消失，提示成功」、`revokingCurrentGoesToLogin`「点退出登录后回到登录页」。
  - `ChangePasswordSection.test.tsx`：设置页修改密码的用例（WEB-U12）在这里——「成功留在本页并提示其它设备需要重新登录」「当前密码不对时在表单上方显示接口的说明」，前半、后半各一条。
- **怎么验证**：`pnpm exec vitest run src/features/account-settings` 通过；`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build` 通过。
- **步骤**：
  - [ ] 写 `SessionList.test.tsx`，跑，确认失败
  - [ ] 实现 `SessionList` 和路由，跑到通过
  - [ ] 跑 `pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`
  - [ ] 提交：`feat(web): 新增账号安全页`

### Task 20：端到端测试

- **改哪些文件**：
  - 修改 `apps/web/e2e/smoke.spec.ts`（首页现在要登录，冒烟测试改成打开登录页）
  - 新建 `apps/web/e2e/auth.spec.ts`、`apps/web/e2e/support.ts`
- **用到的接口**：整套环境（本机是 `./gradlew bootRun` 加 `pnpm build && pnpm start`，Playwright 的配置会自己起前端）；环境变量 `E2E_REGISTRATION_INVITE_CODE`（本机默认 `local-dev-invite-code`）、`E2E_TEMP_PASSWORD`（可选）
- **产出的接口**：

```ts
// e2e/support.ts
export function uniqueUsername(prefix: string): string;                 // 前缀加时间戳，每次运行都不重复
export async function registerThroughUi(page: Page, username: string, password: string, inviteCode: string): Promise<void>;
export async function loginThroughUi(page: Page, username: string, password: string): Promise<void>;
```

  断言用户能看到的结果，不断言页面的内部结构。只在整套环境上才有意义的用例（经过反向代理的响应头、运维命令）没有对应的环境变量时用 `test.skip` 跳过。

  测试的账号：浏览器用例（E2E-04、E2E-06）用 globalSetup 每次运行注册的共用账号；经反向代理的两条用例（E2E-09、E2E-10）用专门的“接口用”账号，globalSetup 只在设了 `E2E_BASE_URL` 时注册它——同一个账号经接口登录会留下活会话，“结束会话”的用例会数错。注册有限流（每分钟 5 次），一轮的注册次数：本机 4 次（共用账号、E2E-02 一次、E2E-03 两次），整套环境 5 次（多接口用账号），持续集成 6 次（再多准备 `e2e_reset` 的一次），所以持续集成把注册限流调到 20（Task 21）。

- **要写的测试**：
  - `smoke.spec.ts`（E2E-01、E2E-09，都标 `@smoke`）：`登录页能打开，页脚显示接口服务正常`、`从外部访问健康检查的接口返回 ok`（保留）、`经反向代理的响应头正确`（`E2E_BASE_URL` 没设置时跳过；用接口用的账号登录，用完注销）。
  - `auth.spec.ts`：
    - `注册后自动登录进入首页 @smoke`（E2E-02；最后断言 `localStorage` 和 `sessionStorage` 都是空的）
    - `邀请码填错后可以重新输入 @smoke`（E2E-03）
    - `未登录打开设置页，登录后回到设置页；退出后看不到内容`（E2E-04）
    - `用临时密码登录后被要求先改密码`（E2E-05；`E2E_TEMP_PASSWORD` 没设置时跳过）
    - `在两个浏览器里登录，结束另一个会话`（E2E-06）
    - `页面的脚本带 nonce`（E2E-07）
    - `没有登录直接访问接口返回 401`（E2E-08）
    - `经反向代理进来时记下的是真实的客户端地址`（E2E-10；`E2E_BASE_URL` 没设置时跳过：经 Caddy 登录后调 `GET /api/v1/auth/sessions`，`ipAddress` 是发起请求的客户端地址——本机是环回地址，持续集成里是编排网络的网桥网关、经 `E2E_EXPECTED_CLIENT_IP` 告诉用例——不是编排网段里 Caddy 自己的地址）
- **怎么验证**：本机先起开发库（仓库根目录 `docker compose -f deploy/compose.dev.yaml up -d`）和接口服务（`services/api` 下 `./gradlew bootRun`），再在 `apps/web` 下 `pnpm exec playwright install chromium && pnpm test:e2e`，全部通过（跳过的用例会标成 skipped）。
- **步骤**：
  - [ ] 起开发库和接口服务，写 `support.ts` 和 `auth.spec.ts`，跑 `pnpm test:e2e`，确认新的用例失败
  - [ ] 改 `smoke.spec.ts`，按测试的结果修页面里的问题（页面的问题回到对应的任务里修，另起提交）
  - [ ] 跑到全部通过
  - [ ] 提交：`test(web): 新增注册登录的端到端用例`

### Task 21：部署和持续集成

- **改哪些文件**：
  - 修改 `deploy/compose.yaml`、`deploy/.env.example`、`deploy/caddy/Caddyfile`、`.github/workflows/ci.yml`
- **要写的测试**：无。配置和编排的改动靠下面三条命令和推送后的持续集成验证。
- **产出的配置**：
  - `compose.yaml` 的接口服务加环境变量 `REGISTRATION_INVITE_CODE: ${REGISTRATION_INVITE_CODE:?请在 .env 里设置 REGISTRATION_INVITE_CODE}`（没有配置就起不来，不给默认值）。`.env.example` 加 `REGISTRATION_INVITE_CODE=`，注释写明用 `openssl rand -base64 18` 生成。
  - `Caddyfile`：全局 `header` 里去掉 `Content-Security-Policy` 那一行（改由 Next.js 逐个请求生成，决策 08）；`handle @api` 里加一个只匹配 `/api/*` 的匹配器，给它的响应加 `>Content-Security-Policy "default-src 'none'; frame-ancestors 'none'"`。接口文档那几个路径不加这一条，否则浏览器里的 Swagger 页面会被挡掉。
  - `ci.yml`：
    - 前端任务：安装依赖之后加一步“生成的类型没有变化”，运行 `pnpm gen:api:check`。
    - 端到端任务：`.env.ci` 的内容加 `REGISTRATION_INVITE_CODE=ci-only-invite-code-000000`；起整套环境之后加一步：用 `curl` 经 `http://127.0.0.1:8088/api/v1/auth/register` 注册 `e2e_reset`（请求头带 `Origin: http://127.0.0.1:8088` 和 JSON 的内容类型），再执行 `docker compose --env-file deploy/.env.ci -f deploy/compose.yaml exec -T api java -jar app.jar --spring.main.web-application-type=none --app.command=reset-password --app.command.username=e2e_reset`，从输出里取出临时密码，写进 `E2E_TEMP_PASSWORD`（`$GITHUB_ENV`）。端到端测试那一步加环境变量 `E2E_REGISTRATION_INVITE_CODE=ci-only-invite-code-000000` 和 `E2E_TEMP_PASSWORD`。
    - 接口服务任务在 Task 14 里改过，这里不动。
- **怎么验证**：
  - 把 `.env.ci` 需要的变量写进仓库外的一个临时文件，`docker compose --env-file <临时文件> -f deploy/compose.yaml config --quiet` 退出码是 0；缺少 `REGISTRATION_INVITE_CODE` 时同一条命令报错。用完删掉临时文件。
  - `docker run --rm -v "$PWD/deploy/caddy/Caddyfile:/etc/caddy/Caddyfile:ro" caddy:2-alpine caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile` 输出 `Valid configuration`。
  - `ruby -ryaml -e 'YAML.load_file(".github/workflows/ci.yml"); puts "ok"'` 输出 `ok`。
  - 推送之后看持续集成的端到端任务通过（Task 23）。
- **步骤**：
  - [ ] 改 `compose.yaml` 和 `.env.example`，跑 `docker compose … config` 的两条命令
  - [ ] 改 `Caddyfile`，跑 `caddy validate`
  - [ ] 改 `ci.yml`，跑 ruby 那一条
  - [ ] 提交四条：`ci(deploy): 配置注册邀请码`、`ci(deploy): 调整反向代理的内容安全策略`、`ci: 比对生成的前端类型`、`ci: 给端到端测试准备重置密码的账号`（类型表里没有 `deploy`，改 `deploy/` 下文件的两条用 `ci(deploy)`）

### Task 22：更新技术文档、规范和各处的 README

**进入条件**：产品负责人已经确认技术设计第 6 章的改动清单。没有确认之前不做这个任务，但可以先做 Task 23 之前的其它任务。

- **要写的测试**：无。文档的改动靠 `python3 scripts/check-docs.py` 验证。
- **改哪些文件**：技术设计第 6 章列出的那些。每份文档内容有变化就升一个小版本，在头部记日期，有修订记录的在修订记录里加一行。
- **做什么**：
  - `docs/technical/技术选型记录.md`：第 3 章新增 T-22 到 T-28（组件库、表单、样式方案、数据请求与状态管理、十进制库、从 OpenAPI 生成前端的类型、CSP 的做法），版本号照 Task 15 实际装的写；第 4 章把“图表”挪到 M3，删掉已经定下来的各项。
  - `docs/technical/总体架构.md`：3.3 节 `account` 负责的实体加上审计日志，`ledger` 加上当前选中的账本；3.5 节的聚合表补同样两处；3.8 节 `shared` 补上这次新增的组件（`SameOriginRequestFilter`、`CurrentUser`、`UuidV7Generator`）和 `config/DomainConfig`；第 5 章的定时任务表登记两个清理任务。
  - `docs/technical/数据模型.md`：3.4 节全局的字典加 `category_templates`，用户级的表加 `ledger_selections`；3.7 节第 1 条写明从表不单独记 `created_by`；第 4 章后面的说明里把审计日志归到 `account`；第 5 章的索引登记 F-001 涉及的表，链接到技术设计。
  - `docs/technical/接口契约.md`：第 3 章补 F-001 的 10 个接口（指向技术设计 2.1、2.2 节）；第 4 章写明文件在 `services/api/openapi.json`、用 `OpenApiContractTest` 比对、重新导出用 `./gradlew exportOpenApi`；第 5 章的索引登记 F-001。
  - `docs/technical/安全设计.md`：3.1 节补顺延的规则和 Cookie 的 `Secure` 怎么判断；3.2 节写明过滤器的做法；第 8 章 CSP 改为由 Next.js 逐个请求生成，反向代理只给 `/api/*` 加 `default-src 'none'`；第 9 章加 `REGISTRATION_INVITE_CODE`；第 10 章写明表在 `account` 模块，动作有哪几个；第 11 章写入限流的阈值；各处的“M0 已有”改成实现到哪一步；第 13 章去掉漏洞扫描这一项。
  - `docs/technical/部署架构.md`：4.1 节的环境变量加 `REGISTRATION_INVITE_CODE`。
  - `standards/安全与隐私规范.md`：第 7 章第 1 条的审计清单，第一行改成“登录成功和失败、退出登录、修改密码、重置密码”。
  - `standards/代码规范.md`：3.7 节第 5 条的例子里“主键的 `UuidGenerator`”改成“应用赋值的主键”；4.2 节的目录补 `proxy.ts` 和 `features/` 的结构；4.3 节第 3 条的样式说法改成 Ant Design 的主题加 CSS Modules；4.5 节补类型生成的做法。
  - `docs/product/问题与澄清记录.md`：新增一条（编号接着现有最后一条）：Q-34 第 7 条的调整（脚本用 nonce，样式保留内联）；会话接口对不属于自己的会话返回 404 的理由；请求正文里缺字段和空串是同一个校验；GR-05 里“不适用”的格子怎么取值；审计清单加上修改密码和重置密码；从表不单独记 `created_by`。
  - `deploy/README.md`：注册邀请码怎么配；运维命令怎么执行（含从输出里取临时密码、转告用户时怎么叮嘱）；3.2 节第 8 步的验证改成打开登录页。
  - `services/api/README.md`：目录里加上 `account`、`ledger`、`bookkeeping` 和新的配置类；命令表加 `./gradlew exportOpenApi`；写明依赖锁定和更新锁文件的办法；样例里“主键由 Hibernate 在保存时生成”的说法改成和决策 13 一致。
  - `apps/web/README.md`：目录（`features/` 下各功能、`proxy.ts`、`src/lib/api/types.gen.ts`）；`pnpm gen:api`；组件库、表单、数据请求的做法。
  - 根目录的 `README.md`、`CLAUDE.md`、`docs/README.md`、`docs/technical/README.md`、`docs/product/README.md`：当前进度、命令、目录，以及“现在还没有登录”和“前端只有全局的 CSS”这两处过时的说法。
- **怎么验证**：`python3 scripts/check-docs.py` 输出“四项核对通过”；用 `git diff --stat` 确认只动了上面列出的文件。
- **步骤**：
  - [ ] 改技术文档（技术选型记录、总体架构、数据模型、接口契约、安全设计、部署架构），跑核对
  - [ ] 提交：`docs(technical): 按 F-001 的设计更新技术文档`
  - [ ] 改两份规范和澄清记录，跑核对
  - [ ] 提交：`docs(standards): 审计清单和代码规范按 F-001 调整`
  - [ ] 改各处的 README 和 `CLAUDE.md`，跑核对
  - [ ] 提交：`docs: 更新部署、两个代码库和仓库的 README`

### Task 23：收尾：状态、推送并开 PR

- **改哪些文件**：
  - 修改 `features/F-001-sign-in-and-ledger/README.md`（状态改成“测试中”）、`features/README.md`（索引里 F-001 的状态、链接）
  - 修改 `features/F-001-sign-in-and-ledger/execution/README.md`（开工前的核对和每个任务的记录是边做边写的；这里补整体评审的结论）、`features/F-001-sign-in-and-ledger/testing/README.md`（测试结果、覆盖率、手工验收还剩下的用例、遗留问题）
- **要写的测试**：无。这个任务把前面各任务的测试重跑一遍并记录结果。
- **做什么**：
  1. 两个代码库的全部检查再各跑一遍：`./gradlew spotlessApply check jacocoTestReport`，`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`；文档核对。
  2. 对整条分支做一次评审（Superpowers 的收尾环节），结论写进执行记录；延后处理的事项写进测试与验收的遗留问题。
  3. 测试与验收里写明：自动化的结果；手工验收 MAN-01 到 MAN-10 留给产品负责人，其中 MAN-08 依赖测试环境启用 HTTPS。
  4. `python3 scripts/check-docs.py` 通过后推送分支，按[评审与发布](../../../standards/评审与发布.md)第 1 章写 PR 的描述：做了什么、为什么、怎么验证的、对数据和接口的影响、关联的 issue 和 feature（`Refs: #13`）、对照清单的自审结论。
- **怎么验证**：PR 在 GitHub 上建好；持续集成的四个任务（文档、前端、接口服务、端到端）都通过。都通过之后用 squash 合并（M1 期间产品负责人授权的做法），合并后本地 `git fetch --prune`、切回 `main` 并 `git pull --ff-only`。
- **步骤**：
  - [ ] 跑两个代码库的全部检查和文档核对
  - [ ] 整条分支的评审，结论写进执行记录
  - [ ] 更新状态、索引、测试与验收
  - [ ] 提交：`docs(features): F-001 开发完成，登记执行记录和测试结果`
  - [ ] 推送并开 PR；等持续集成通过后合并

## 5. 完成的标准

- 23 个任务的“怎么验证”都按写的结果通过；每个任务至少一次提交，每条提交只做一件事。
- 测试用例里自动化的部分都落成了测试：接口服务的方法名和用例编号的对应关系写在该测试类的注释里；前端用例的 `it('…')` 写编号对应的意思。
- 手工验收的用例（MAN-01 到 MAN-10）不在这个计划里，留到验收环节由产品负责人在测试环境上对照。
- PR 的四项检查通过并合并进 `main`。之后是测试环境的部署和验收（[问题与澄清记录](../../../docs/product/问题与澄清记录.md)里延后的测试环境，issue #8）。
