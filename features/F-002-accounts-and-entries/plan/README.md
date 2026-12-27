# 计划

| 项目 | 内容 |
|---|---|
| 版本 | v0.1 |
| 日期 | 2026-12-27 |
| 状态 | 已通过（2026-12-27） |
| 依据 | 技术设计 v0.1、测试用例 v0.1 |

依据技术设计生成的、任务粒度的编码和测试计划。写法见 [feature 开发](../../README.md)。

> **给按计划自动执行的工具**：按顺序一次执行一个任务。任务标题是 `Task N：一句话说明`，每个任务的步骤用复选框（`- [ ]`）跟踪。执行情况记进[执行记录](../execution/README.md)。

**目标**：用户在个人账本里添加资金账户、填期初余额，记收入、支出和现金账户之间的转账，修改和删除流水，在首页看到每个账户和全部账户的余额。

**做法**：接口服务按 DDD 分层，先做两张表的聚合和领域规则，再做查询、幂等、应用服务和接口；前端先落公共件（图标、金额、日期），再做首页、账户、流水、记一笔；最后端到端和文档。每个任务结束时两个代码库的检查都是通过的。

**技术栈**：Java 21、Spring Boot 4.1.4、JPA、Flyway、PostgreSQL 18、JUnit 5、Testcontainers；Next.js 16.5.3、React 19.3.1、Ant Design 6.7.5（加 `@ant-design/icons` 6.3.4）、TanStack Query 5.108.10、decimal.js 10.6.0、Vitest、Playwright。

**依据的设计**：[技术设计](../design/README.md)、[技术决策记录](../adr/README.md)、[需求规格](../requirements/README.md)；用例见[测试用例](../test-cases/README.md)，下文用“ACT-I01”“TXN-U10”这样的编号指它们。

## 1. 全局约束

每个任务的要求都包含这一节。F-001 的计划[第 1 节](../../F-001-sign-in-and-ledger/plan/README.md)里已经写过、这里仍然有效的约束（分支与提交、提交之前的检查、分层、命名、时间、数据库、测试、前端、本机的硬约束）照抄适用，执行每个任务前先读那一节。仍然要用到、容易漏的几条：本机的 Docker 走 colima，连数据库的测试要先导出 `DOCKER_HOST` 和 `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`（值见那一节）；开发库是 5433 端口的 `familyfinance`，5432 上的 `family_finance` 不是本项目的；生成的 `src/lib/api/types.gen.ts` 不格式化、不检查。下面只写 F-002 新增或不同的地方。

**分支与提交**：两个代码库都在分支 `feature/f-002-accounts-and-entries` 上做；脚注写 `Refs: #14` 和 `Feature: F-002`。

**术语**：`Account` 专指资金账户（放 `bookkeeping/domain`）；登录的账号是 `User`，`account` 包这次不动。资金账户的错误码枚举叫 `FundAccountErrorCode`（`ACT_` 开头），交易的叫 `TransactionErrorCode`（`TXN` 开头），都放 `bookkeeping/domain/exception`（决策 11）。

**金额**（代码规范 2.2、数据模型 3.6）：一律 `BigDecimal`，不从 `double` 构造（ArchUnit `neverBuildsBigDecimalFromDouble`）；原币金额、币种、汇率、本位币金额四个值一起保存；本位币金额 = 原币金额 × 汇率，`HALF_UP` 保留两位；币种等于本位币时汇率是 1。金额的比较用 `compareTo`。

**账本的隔离**（数据库规范第 3、9 章，安全设计第 5 章）：`accounts`、`transactions` 带 `ledger_id NOT NULL`；交易引用账户和分类用复合外键 `(id, ledger_id)`；仓储的每个查询方法都带账本的标识；账本的标识只从路径里取。

**时间**（设计 1.2 节）：新实体 `Account`、`Transaction` 里不存时钟，不用 `@PrePersist`、`@PreUpdate` 取时间，也不要在 `@PostLoad` 里 `new MicrosecondClock(Clock.systemUTC())`（F-001 遗留 5 的缺陷，Task 9 回改）。创建时间和修改时间由调用方传入：工厂方法和每个修改方法都带 `Instant now`，应用服务取 `Instant.now(clock)`；`@PrePersist`、`@PostLoad` 只补“已保存”的标记（照 `account/domain/Session.java`）。

**“今天”**（GR-26）：业务日期的“今天”按 `Asia/Shanghai` 算：`LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")))`，`clock` 是注入的。写在一个地方（`TransactionPolicyDomainService` 和应用服务共用的一个常量加一个小函数，放 `bookkeeping/domain`），别处不要各算各的。

**并发**（决策 04）：记一笔、转账、改交易时先按标识从小到大锁涉及的账户行（`AccountRepository.findAllForUpdate`）；改期初、改类型和币种、归档时先 `findByIdForUpdate` 锁住这一个账户再做检查。事务边界在应用服务的公开方法上，锁和检查必须在同一个事务里。

**幂等**（决策 05、06）：记一笔和转账的接口要求带 `Idempotency-Key`。Controller 用 `@RequestHeader(value = "Idempotency-Key", required = false)` 取，缺了由应用服务抛 `VALIDATION_FAILED`（`details` 里 `field` 是 `Idempotency-Key`、`code` 是 `REQUIRED`）。不用 `required = true`：缺请求头的异常现有的 `GlobalExceptionHandler` 不处理，会变成 500。

**余额**（决策 02）：余额不落库，任何地方都不要给 `accounts` 加余额的列，也不要在记账时更新账户。

**币种的小数位**（决策 12）：不在 `bookkeeping` 里写死，由应用服务调 `currency` 模块的 `CurrencyQueryService.decimalsOf(code)`，再传给领域服务。

**已删除的交易**：余额、流水列表、默认值、“有没有交易”里都不含已删除的——除了“有没有交易”（`existsByAccount`）含已删除但还没清除的：这些交易在 M5 可以恢复，恢复后币种必须还对得上。

**新实体和迁移在同一个任务里提交**（`ddl-auto: validate`）。每次建表除了写迁移和两个 CSV，还要改 `SchemaMatchesDesignMigrationTest`：它把“库里恰好是哪些表、哪些外键”写死在测试类里（`BUSINESS_TABLES`、`TABLE_LIST`、`EXPECTED_FOREIGN_KEYS`），只加 CSV 不改它必然失败。迁移测试放在模块根（`bookkeeping/AccountsMigrationTest.java`，和 `CategoriesMigrationTest` 一样），不放 `infrastructure/persistence/`。新接口加进 `OpenApiContractTest` 的清单（它的 `@DisplayName` 里写死了接口的数量，每次跟着改），并运行 `./gradlew exportOpenApi` 重新导出 `openapi.json`，同一个任务里提交。

## 2. 重点关注

规格隐含、但容易漏测的情形。每一项都挂到了负责它的任务上。

1. 两个请求同时带同一个幂等键提交：恰好记一笔，两个响应相同，不是 500。TXN-I29、TXN-D08，Task 4、Task 6。
2. 业务失败（例如账户已归档）时幂等键没有被占住，改正之后用同一个键能重试。TXN-I28，Task 6。
3. 把期初日期改到某笔交易之后，和同时往上记一笔更早的交易：两边都先锁账户的行，后到的那个被拦下。TXN-D10、ACT-I33，Task 3、Task 5。
4. “今天”按账本的时区算：UTC 的 16:30 在上海已经是第二天。TXN-U12、WEB-U18，Task 2、Task 10。
5. 金额的小数位超过币种的规定（`1.005`）被拒，`12.50` 原样保存，本位币金额不多不少。TXN-I22、TXN-U03，Task 2、Task 6。
6. 删除一笔交易之后余额还原、流水里没有它、默认值退到再往前的一笔。TXN-I48、TXN-I57，Task 6、Task 7。
7. 已归档账户的余额仍计入合计，它的流水照常能查。ACT-I42，Task 5、Task 6。
8. 交易的日期和记账时间都相同时，列表的顺序稳定（按标识兜底）。TXN-D06，Task 3。
9. 账户归档之后，它上面的流水仍可以改金额和备注：编辑时只检查改动了的引用。TXN-I46a，Task 2、Task 6。

## 3. 任务清单

| 编号 | 任务 | 代码库 | 分支 | 负责人 | 进度 |
|---|---|---|---|---|---|
| 1 | 资金账户的表和聚合 | `services/api` | `feature/f-002-accounts-and-entries` | 助手 | 未开始 |
| 2 | 交易的表、聚合和跨聚合的检查 | `services/api` | 同上 | 助手 | 未开始 |
| 3 | 余额的计算、默认值和行锁 | `services/api` | 同上 | 助手 | 未开始 |
| 4 | 幂等 | `services/api` | 同上 | 助手 | 未开始 |
| 5 | 账户的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 6 | 记账的应用服务和接口 | `services/api` | 同上 | 助手 | 未开始 |
| 7 | 分类的只读接口和记账的默认值 | `services/api` | 同上 | 助手 | 未开始 |
| 8 | 清除已删除的交易和过期的幂等键 | `services/api` | 同上 | 助手 | 未开始 |
| 9 | 接口服务的收尾：契约、架构、F-001 延后的三件事 | `services/api` | 同上 | 助手 | 未开始 |
| 10 | 前端的公共件：图标、金额的格式化、“今天” | `apps/web` | 同上 | 助手 | 未开始 |
| 11 | 首页的账户总览 | `apps/web` | 同上 | 助手 | 未开始 |
| 12 | 账户管理、添加和编辑账户 | `apps/web` | 同上 | 助手 | 未开始 |
| 13 | 流水列表、详情、编辑和删除 | `apps/web` | 同上 | 助手 | 未开始 |
| 14 | 记一笔和转账 | `apps/web` | 同上 | 助手 | 未开始 |
| 15 | 端到端用例 | `apps/web` | 同上 | 助手 | 未开始 |
| 16 | 文档同步 | 文档 | 同上 | 助手 | 未开始 |
| 17 | 收尾：整条分支的评审、执行记录、测试与验收、PR | 全部 | 同上 | 助手 | 未开始 |

下面的路径省略前缀：接口服务是 `services/api/src/main/java/io/github/cwowhappy/familyfinance/`（测试把 `main` 换成 `test`），前端是 `apps/web/src/`。

## 4. 接口服务

### Task 1：资金账户的表和聚合

- **改哪些文件**：
  - 新建 `services/api/src/main/resources/db/migration/V0009__create_accounts.sql`
  - 新建 `bookkeeping/domain/` 下的 `Account.java`、`CreditTerms.java`、`AccountType.java`、`AccountStatus.java`、`AccountCategory.java`、`AccountRepository.java`、`exception/FundAccountErrorCode.java`、`exception/FundAccountException.java`
  - 新建 `bookkeeping/infrastructure/persistence/JpaAccounts.java`、`AccountRepositoryImpl.java`
  - 修改测试的 `schema/SchemaMatchesDesignMigrationTest.java`（`BUSINESS_TABLES`、`TABLE_LIST` 加 `accounts`；`EXPECTED_FOREIGN_KEYS` 加 `fk_accounts_ledger_id`、`fk_accounts_currency_code`、`fk_accounts_created_by`；类注释里的“九张”改成“十张”）、`src/test/resources/schema/expected-columns.csv`、`src/test/resources/schema/expected-indexes.csv`
  - 测试 `bookkeeping/domain/AccountTest.java`、`CreditTermsTest.java`、`bookkeeping/AccountsMigrationTest.java`（放模块根，和 `CategoriesMigrationTest` 一样）
- **用到的接口**：`shared/domain/model/Money`（`of`、`add`、`subtract`、`compareTo` 走 `amount()`）、`UuidV7Generator.next()`、`MicrosecondClock`、`DomainException`、`ErrorCode`；实体映射的写法照 `ledger/domain/Ledger.java`（应用赋值的主键、`@Transient` 的字段），**时间戳的写法不要照它**：实体里不存时钟，不用 `@PrePersist`、`@PreUpdate` 取时间，`@PrePersist`、`@PostLoad` 只补“已保存”的标记（照 `account/domain/Session.java`），时间由调用方传入（全局约束的“时间”一条）；迁移的写法照 `V0006__create_ledgers.sql`、`V0008__create_categories.sql`（`UNIQUE (id, ledger_id)`、带前缀的约束名）。
- **产出的接口**：

```java
public class Account {                                   // 聚合根
  public static Account create(UUID id, UUID ledgerId, String name, AccountType type, String currency,
      String icon, int sortOrder, Money openingBalance, LocalDate openingDate, CreditTerms terms,
      UUID createdBy, Instant now);                     // icon 为空时按类型填默认的键；信用卡的条款不全时抛 VALIDATION_FAILED（REQUIRED）
  public static String defaultIconKey(AccountType type); // cash、debit-card、third-party、stored-value、credit-card
  public AccountCategory category();                     // 由类型决定：CASH 或 CREDIT
  public boolean isCash();
  public boolean isActive();
  public void updateDetails(String name, String icon, int sortOrder, CreditTerms terms, Instant now);
  public void changeTypeAndCurrency(AccountType type, String currency, boolean hasTransactions,
      CreditTerms terms, Instant now);   // 改成信用卡时条款一起传入（缺项抛 VALIDATION_FAILED/REQUIRED），改出时条款清空
  public void changeOpening(Money openingBalance, LocalDate openingDate, LocalDate today,
      Optional<LocalDate> earliestTransactionDate, Instant now);   // 已归档时抛 ACT_ARCHIVED
  public void archive(Instant now);                      // 信用卡的期初欠款不为 0 时抛 ACT_CREDIT_OUTSTANDING
  public void unarchive(Instant now);
  // 只读的 getter 同 Ledger 的风格；没有 clock 字段；@PrePersist、@PostLoad 只设“已保存”的标记，不取时间
}
public record CreditTerms(BigDecimal creditLimit, int statementDay, int dueDay, BigDecimal minPaymentRatio) {
  public static final BigDecimal DEFAULT_MIN_PAYMENT_RATIO = new BigDecimal("0.10");
  public static CreditTerms of(BigDecimal creditLimit, Integer statementDay, Integer dueDay, BigDecimal minPaymentRatio);
}
public interface AccountRepository {
  Account save(Account account);
  Optional<Account> findById(UUID ledgerId, UUID accountId);
  List<Account> findAllByLedgerId(UUID ledgerId, boolean includeArchived);   // 按 sort_order、created_at 排
}
```

  迁移的列、约束、索引照技术设计 3.2 节 `accounts`（外键列都要有索引，数据库规范 6.1：`ix_accounts_ledger_id`、`ix_accounts_currency_code`、`ix_accounts_created_by`）；`V0009` 的第一行注释写 `-- F-002 …`。

`icon` 为空时由 `Account.create` 按类型填默认的键（类型名转小写、下划线变连字符），放在领域层，单元测试才好断言（ACT-U01、ACT-I11）。

- **要写的测试**：
  - `AccountTest`（纯单元）：ACT-U01 到 ACT-U11a，每个编号一个方法，ACT-U03、ACT-U04、ACT-U06、ACT-U07 表驱动；每个修改方法都断言 `updatedAt` 变成传入的 `now`。
  - `CreditTermsTest`：范围和默认比例（ACT-U02、ACT-U03 的一部分）。
  - `AccountsMigrationTest`（Testcontainers，直接用 JDBC 插行）：ACT-D02、ACT-D03、ACT-D04、ACT-D06、ACT-D07；ACT-D01 里 `accounts` 的部分（对照两个 CSV）。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（`SchemaMatchesDesignMigrationTest` 认新表）。
- **步骤**：
  - [ ] 写迁移 `V0009`、两个 CSV 里 `accounts` 的行和 `SchemaMatchesDesignMigrationTest` 的表清单，跑 `SchemaMatchesDesignMigrationTest`，确认通过（这时还没有实体，`ddl-auto: validate` 只核对他已有的表）
  - [ ] 写 `AccountTest`、`CreditTermsTest`，跑，确认失败（类不存在）
  - [ ] 实现 `Account`、`CreditTerms`、枚举、异常和仓储，跑到通过
  - [ ] 写 `AccountsMigrationTest`，跑，确认失败；实现 `JpaAccounts`、`AccountRepositoryImpl`，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增资金账户的表和聚合`

### Task 2：交易的表、聚合和跨聚合的检查

- **改哪些文件**：
  - 新建 `db/migration/V0010__create_transactions.sql`
  - 新建 `bookkeeping/domain/` 下的 `Transaction.java`、`TransactionType.java`、`TransactionSource.java`、`AccountSnapshot.java`、`CategorySnapshot.java`、`TransactionRepository.java`、`LedgerDates.java`、`exception/TransactionErrorCode.java`、`exception/TransactionException.java`
  - 新建 `bookkeeping/domain/service/TransactionPolicyDomainService.java`
  - 修改 `bookkeeping/domain/CategoryRepository.java`（加 `Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id)`）和它的实现
  - 修改 `config/DomainConfig.java`（装配领域服务）
  - 新建 `bookkeeping/infrastructure/persistence/JpaTransactions.java`、`TransactionRepositoryImpl.java`
  - 新建 `currency` 模块（到现在没有任何代码）的只读查询：`currency/domain/Currency.java`、`CurrencyRepository.java`、`currency/application/CurrencyQueryService.java`、`currency/infrastructure/persistence/JpaCurrencies.java`、`CurrencyRepositoryImpl.java`（读 V0005 已建的 `currencies` 表，不建表、不加迁移）
  - 修改 `schema/SchemaMatchesDesignMigrationTest.java`（表清单加 `transactions`；外键加 `fk_transactions_ledger_id`、`fk_transactions_currency_code`、`fk_transactions_account_ledger`、`fk_transactions_to_account_ledger`、`fk_transactions_category_ledger`、`fk_transactions_created_by`、`fk_transactions_deleted_by`；类注释里的“十张”改成“十一张”）、`src/test/resources/schema/expected-columns.csv`、`src/test/resources/schema/expected-indexes.csv`（外键列都要有索引，数据库规范 6.1：`ix_transactions_currency_code`、`ix_transactions_account_id`、`ix_transactions_to_account_id`、`ix_transactions_category_id`、`ix_transactions_created_by`、`ix_transactions_deleted_by`）
  - 测试 `bookkeeping/domain/TransactionTest.java`、`LedgerDatesTest.java`、`domain/service/TransactionPolicyDomainServiceTest.java`、`bookkeeping/TransactionsMigrationTest.java`、`currency/CurrencyQueryServiceIntegrationTest.java`
- **用到的接口**：`Money.multiply(factor, scale, RoundingMode)`、`Money.CONVERTED_SCALE`；`CategoryType`、`CategoryStatus`（已有）；Task 1 的 `AccountType`、`AccountStatus`；`currencies` 表的列见 `V0005__create_currencies.sql`。
- **产出的接口**：

```java
public final class LedgerDates {                         // 账本的时区（GR-26）和“今天”
  public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  public static LocalDate today(Clock clock) { return LocalDate.now(clock.withZone(ZONE)); }
}
public class Transaction {                               // 聚合根
  public static Transaction record(UUID id, UUID ledgerId, TransactionType type, Money amount,
      BigDecimal exchangeRate, LocalDate transactionDate, UUID accountId, UUID categoryId,
      boolean categoryIsPrincipalFlow, String note, UUID createdBy, Instant now);      // INCOME、EXPENSE
  public static Transaction transfer(UUID id, UUID ledgerId, Money amount, BigDecimal exchangeRate,
      LocalDate transactionDate, UUID fromAccountId, UUID toAccountId, String note, UUID createdBy, Instant now);
  public void change(TransactionType type, Money amount, BigDecimal exchangeRate, LocalDate transactionDate,
      UUID accountId, UUID toAccountId, UUID categoryId, boolean categoryIsPrincipalFlow, String note, Instant now);
      // type 必须和原来的一样，不一样抛 TXN_TYPE_IMMUTABLE
  public void delete(Instant now, UUID userId);
  public boolean isDeleted();
}
public record AccountSnapshot(UUID id, UUID ledgerId, AccountType type, AccountStatus status,
    String currency, LocalDate openingDate) {}
public record CategorySnapshot(UUID id, UUID ledgerId, CategoryType type, boolean isPrincipalFlow,
    CategoryStatus status) {}
public final class TransactionPolicyDomainService {      // 纯函数，不依赖 Spring
  public void checkForRecord(Transaction transaction, AccountSnapshot account, AccountSnapshot toAccount,
      CategorySnapshot category, int currencyDecimals, LocalDate today);
  public void checkForChange(Transaction transaction, Transaction before, AccountSnapshot account,
      AccountSnapshot toAccount, CategorySnapshot category, int currencyDecimals, LocalDate today);
  // 新建：所有引用都要能用。编辑：只有和 before 比改动了的账户或分类才查“能不能用”，没变的不查（设计 1.3 节）。
  // 转账时 category 为 null、toAccount 非空；收入支出时相反。不满足时抛 TransactionException（TXN_ACCOUNT_NOT_USABLE、
  // TXN_CATEGORY_NOT_USABLE、TXN_AMOUNT_SCALE_EXCEEDED、TXN_DATE_AFTER_TODAY、TXN_DATE_BEFORE_OPENING、TXN_CURRENCY_MISMATCH；
  // 用例 TXN-U10 到 TXN-U13）
}
public interface TransactionRepository {
  Transaction save(Transaction transaction);
  Optional<Transaction> findByLedgerIdAndId(UUID ledgerId, UUID transactionId);     // 含已删除的
  boolean existsByAccount(UUID ledgerId, UUID accountId);                           // 转出或转入都算；含已删除但没清除的
  Optional<LocalDate> findEarliestTransactionDate(UUID ledgerId, UUID accountId);   // 转出或转入都算；不含已删除的
}
// currency 模块（只读，决策 12）：
public class Currency { public String getCode(); public String getName(); public int getDecimals(); }  // 只读的实体，映射 currencies
public interface CurrencyRepository { Optional<Currency> findByCode(String code); }
public class CurrencyQueryService { public int decimalsOf(String code); }   // 代码不在表里时抛 IllegalStateException
```

- **要写的测试**：
  - `TransactionTest`：TXN-U01 到 TXN-U09（TXN-U03 表驱动）。
  - `LedgerDatesTest`：`today` 在 `Asia/Shanghai` 的边界（UTC 15:59、16:00 两个时刻）。
  - `TransactionPolicyDomainServiceTest`：TXN-U10 到 TXN-U13，TXN-U10 表驱动（含两个账户币种不一样的一行）；TXN-U12 用 `Clock.fixed`。
  - `CurrencyQueryServiceIntegrationTest`（Testcontainers）：人民币的小数位是 2。`ArchitectureTest` 的模块清单是从代码里现算的，`currency` 自动成为模块、受同样的规则约束。
  - `TransactionsMigrationTest`：TXN-D02 到 TXN-D04；ACT-D05；TXN-D01 里 `transactions` 的部分。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check` 通过（含 `ArchitectureTest`：领域服务不加 Spring 的注解）。
- **步骤**：
  - [ ] 写迁移 `V0010`、两个 CSV 和 `SchemaMatchesDesignMigrationTest` 的表清单（同 Task 1），跑 `SchemaMatchesDesignMigrationTest`
  - [ ] 写 `TransactionTest`、`LedgerDatesTest`，跑，确认失败；实现 `Transaction`、枚举、`LedgerDates`，跑到通过
  - [ ] 写 `TransactionPolicyDomainServiceTest`，跑，确认失败；实现领域服务并在 `DomainConfig` 装配，跑到通过
  - [ ] 写 `TransactionsMigrationTest`，跑，确认失败；实现仓储，跑到通过
  - [ ] 写 `CurrencyQueryServiceIntegrationTest`，跑，确认失败；实现 `currency` 模块的只读查询，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增交易的表、聚合和跨聚合的检查`

### Task 3：余额的计算、默认值和行锁

- **改哪些文件**：
  - 新建 `bookkeeping/domain/service/AccountBalanceDomainService.java`、`bookkeeping/domain/TransactionSums.java`、`bookkeeping/domain/RecordedRefs.java`、`TransactionPage.java`
  - 修改 `bookkeeping/domain/AccountRepository.java`、`TransactionRepository.java` 及两个实现、`JpaAccounts`、`JpaTransactions`
  - 修改 `config/DomainConfig.java`
  - 测试 `bookkeeping/domain/service/AccountBalanceDomainServiceTest.java`、`infrastructure/persistence/TransactionQueriesTest.java`、`AccountLockingTest.java`
- **产出的接口**：

```java
public record TransactionSums(UUID accountId, BigDecimal income, BigDecimal expense, BigDecimal transferOut,
    BigDecimal transferIn) {}
public record RecordedRefs(UUID accountId, UUID categoryId) {}     // 转账时 categoryId 为 null
public record TransactionPage(List<Transaction> items, long total) {}   // 领域自己的分页结果：领域层不依赖 Spring Data 的 Page、Pageable（架构规则）
// AccountRepository 加：
  List<Account> findAllForUpdate(UUID ledgerId, Collection<UUID> accountIds);   // 声明方式见代码块下面
  Optional<Account> findByIdForUpdate(UUID ledgerId, UUID accountId);
// TransactionRepository 加：
  Map<UUID, TransactionSums> summarizeByAccount(UUID ledgerId, Collection<UUID> accountIds);   // 不含已删除的；结果里恰好是问到的账户，没有交易的四项全 0
  Optional<RecordedRefs> findLastRecorded(UUID ledgerId, UUID userId, TransactionType type);   // 按 created_at 倒序、id 倒序取一笔
  TransactionPage findAllByLedgerId(UUID ledgerId, UUID accountId /* 可空 */, int page, int pageSize);
  // 排序固定：transaction_date 倒序、created_at 倒序、id 倒序（接口设计 3.6）；页码从 0 起，每页条数的上限由应用服务管；带 accountId 时转出和转入都算
public final class AccountBalanceDomainService {
  public BigDecimal cashBalance(Account account, TransactionSums sums);            // BR-06
  public BigDecimal outstanding(Account account, TransactionSums sums);            // BR-07：期初欠款（本 feature 没有别的项）
  public BigDecimal usedCredit(CreditTerms terms, BigDecimal outstanding);          // max(欠款, 0)
  public BigDecimal availableCredit(CreditTerms terms, BigDecimal outstanding);    // 额度 − 欠款
}
```

两个加锁的查询声明在 `JpaAccounts` 上，不用原生 SQL：`@Lock(LockModeType.PESSIMISTIC_WRITE)` 加 `@Query("select a from Account a where a.ledgerId = :ledgerId and a.id in :ids order by a.id")`（`findByIdForUpdate` 同理，条件是 `a.id = :accountId`），排序由查询保证。这是仓库里第一次用悲观锁（注解加在方法声明上的写法同 `JpaLedgers` 的 `@EntityGraph`）；执行时查清了这个版本（Hibernate 7.4）的行为：发到 PostgreSQL 的是 `for no key update`，没有事务时调用抛 `InvalidDataAccessApiUsageException`。`@Lock` 要在事务里才生效，所以只在应用服务的事务里调用，仓储的实现里不包事务。

- **要写的测试**：
  - `AccountBalanceDomainServiceTest`：ACT-U12、ACT-U13（表驱动）。
  - `TransactionQueriesTest`（Testcontainers，用仓储和 JDBC 造数据）：ACT-D08、ACT-D09、TXN-D05、TXN-D06。
  - `AccountLockingTest`（Testcontainers，两个事务）：TXN-D10——事务一 `findAllForUpdate` 后不提交，事务二在另一个线程调同一个方法，断言它被挡住，直到事务一结束。
- **怎么验证**：`./gradlew test --tests '*bookkeeping*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check`。
- **步骤**：
  - [ ] 写 `AccountBalanceDomainServiceTest`，跑，确认失败；实现领域服务，跑到通过，在 `DomainConfig` 装配
  - [ ] 写 `TransactionQueriesTest`，跑，确认失败；实现四个查询，跑到通过
  - [ ] 写 `AccountLockingTest`，跑，确认失败（方法不存在）；实现两个加锁的查询，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增余额的计算、交易的汇总查询和账户的行锁`

### Task 4：幂等

- **改哪些文件**：
  - 新建 `db/migration/V0011__create_idempotency_keys.sql`
  - 新建 `bookkeeping/domain/IdempotencyGateway.java`、`StoredResponse.java`、`RequestFingerprint.java`（端口）
  - 新建 `bookkeeping/infrastructure/persistence/JacksonRequestFingerprint.java`（`RequestFingerprint` 的实现：解析 JSON 要用 Jackson，而架构规则禁止领域层、应用层依赖它）
  - 新建 `bookkeeping/infrastructure/persistence/JdbcIdempotencyAdapter.java`（用 `JdbcTemplate`，没有 JPA 的接口，所以叫 Jdbc）
  - 修改 `schema/SchemaMatchesDesignMigrationTest.java`（表清单加 `idempotency_keys`；外键加 `fk_idempotency_keys_user_id`；类注释里的“十一张”改成“十二张”）、`src/test/resources/schema/expected-columns.csv`、`src/test/resources/schema/expected-indexes.csv`
  - 测试 `bookkeeping/infrastructure/persistence/RequestFingerprintTest.java`（跟着实现走，仍是不连库的单元测试）、`bookkeeping/IdempotencyKeysMigrationTest.java`、`bookkeeping/infrastructure/persistence/IdempotencyAdapterIntegrationTest.java`
- **产出的接口**：

```java
public interface IdempotencyGateway {
  boolean tryReserve(UUID userId, String key, String fingerprint);   // INSERT … ON CONFLICT DO NOTHING：插进去是真
  Optional<StoredResponse> findStored(UUID userId, String key);      // 读键的行：指纹和第一次的结果（可能还没有）
  void storeResponse(UUID userId, String key, int status, Object body);   // Task 6 起传对象，由适配器用自动装配的 ObjectMapper 序列化（应用层不依赖 Jackson）
  int deleteOlderThan(Instant threshold);
}
public record StoredResponse(String fingerprint, Integer status, String body) {}
public interface RequestFingerprint {                                           // 领域层的端口；实现 JacksonRequestFingerprint 在基础设施层
  String of(String method, String path, String jsonBody);    // 方法、路径、正文一起散列；正文解析成树、按键排序后再序列化；解析不了时对原文散列
}
```

  适配器 `JdbcIdempotencyAdapter` 用 `JdbcTemplate`（`INSERT … ON CONFLICT (user_id, idempotency_key) DO NOTHING`），和业务在同一个事务里。端口和适配器的名字以本任务为准（技术设计 1.4 节已经按这里改过）。这个行为 2026-12-27 已经在 postgres:18-alpine 上按默认的 `READ COMMITTED` 核实过（事务一未提交时事务二的插入被挡住，提交后返回 0 行且同一事务里能读到事务一的行；回滚时事务二插入成功；唯一约束的异常之后同一事务里后面的语句不再执行）。`IdempotencyAdapterIntegrationTest` 把它固定成用例。

- **要写的测试**：`RequestFingerprintTest`（TXN-U14）；`IdempotencyKeysMigrationTest`（TXN-D07；TXN-D01 里这张表的部分）；`IdempotencyAdapterIntegrationTest`（TXN-D08：两个 `TransactionTemplate`，一个未提交时另一个 `tryReserve` 返回 false 并能读到；回滚时返回 true）。
- **怎么验证**：`./gradlew test --tests '*Idempotency*' --tests '*RequestFingerprint*'` 输出 `BUILD SUCCESSFUL`；`./gradlew spotlessApply check`。
- **步骤**：
  - [ ] 写迁移 `V0011`、两个 CSV 和 `SchemaMatchesDesignMigrationTest` 的表清单（同 Task 1）；跑 `SchemaMatchesDesignMigrationTest`
  - [ ] 写 `RequestFingerprintTest`，跑，确认失败；实现，跑到通过
  - [ ] 写 `IdempotencyAdapterIntegrationTest`、`IdempotencyKeysMigrationTest`，跑，确认失败；实现适配器，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增幂等键的表和存取`

### Task 5：账户的应用服务和接口

- **改哪些文件**：
  - 新建 `bookkeeping/application/AccountService.java`、`application/dto/CreateAccountRequest.java`、`UpdateAccountRequest.java`、`AccountResponse.java`、`AccountListResponse.java`、`AccountTotals.java`
  - 新建 `bookkeeping/api/AccountController.java`
  - 修改 `shared/api/OpenApiContractTest.java`（接口清单加 6 个）、`services/api/openapi.json`
  - 测试 `bookkeeping/application/AccountServiceTest.java`、`bookkeeping/api/AccountControllerValidationTest.java`、`AccountEndpointsIntegrationTest.java`
- **用到的接口**：Task 1 到 Task 3 的全部产出；`ledger/application/LedgerAccessService` 的 `requireRead`（读）和 `requireManageAccount`（写，这个任务新增：权限的枚举 `LedgerPermission` 在 `ledger.domain`，别的模块不能引用它，照 `requireRead` 的先例在应用层固定一档）、`LedgerService.getLedger(ledgerId)`（取启用的币种）；`DomainException` 转成 422 由 `GlobalExceptionHandler` 做；名称重复时 PostgreSQL 的唯一约束异常由应用服务转成 `ACT_NAME_DUPLICATE`：先查一遍，再在 `save` 外捕获兜底——`AuthService.register` 自己不加事务、内层服务自己提交，所以接得住；这里事务在应用服务的方法上，仓储的 `AccountRepositoryImpl.save` 在 persist 或 merge 之后立即 flush，违例在 `save` 处抛出才接得住（否则并发的重名落到 500）。
- **产出的接口**：

```java
public class AccountService {
  public AccountResponse create(UUID userId, UUID ledgerId, CreateAccountRequest request);        // @Transactional
  public AccountResponse update(UUID userId, UUID ledgerId, UUID accountId, UpdateAccountRequest request);
  public AccountResponse get(UUID userId, UUID ledgerId, UUID accountId);
  public AccountListResponse list(UUID userId, UUID ledgerId, boolean includeArchived);
  public void archive(UUID userId, UUID ledgerId, UUID accountId);
  public void unarchive(UUID userId, UUID ledgerId, UUID accountId);
}
// CreateAccountRequest（Bean Validation）：name @NotBlank @Size(max = 20)；type（可空，缺省 DEBIT_CARD，由应用服务填）；
//   currency（可空，缺省本位币）；icon @Size(max = 64)（可空，缺省按类型的默认键）；openingBalance（可空，缺省 0）；
//   openingDate（可空，缺省今天）；creditLimit @Positive；statementDay、dueDay @Min(1) @Max(28)；
//   minPaymentRatio @DecimalMin("0.000001") @DecimalMax("1")。没有 sortOrder。
// UpdateAccountRequest：字段相同，type、sortOrder、currency、openingBalance、openingDate 都是 @NotNull。
// 用两个 DTO，不用校验分组：缺省值只在新建时有意义，接口文档里新建和编辑的必填项也不同。
// 条件必填（信用卡的条款）由 Account.create 判，抛 VALIDATION_FAILED，details 里每个缺的字段一项 REQUIRED。
// AccountResponse 的字段见技术设计 2.1 节；每个字段标 @Schema(requiredMode = REQUIRED)，可为空的再标 nullable = true。
```

  Controller 的路径常量：`PATH_ACCOUNTS = "/api/v1/ledgers/{ledgerId}/accounts"`。更新、归档、取消归档之前 `findByIdForUpdate` 锁住账户；`update` 里查 `existsByAccount`（给 `changeTypeAndCurrency`）和 `findEarliestTransactionDate`（给 `changeOpening`）；`ACT_OPENING_DATE_AFTER_TRANSACTIONS` 的 `details` 里带受影响的交易最多 5 条（日期、金额、分类名）：受影响的 = 交易日期**早于**新期初日期的交易（挪过去之后它们违反“交易日期不能早于期初日期”），按日期正序取最早的几笔，总数另算——给 `TransactionRepository` 加一个只读的查询方法 `findAffectedByOpeningDate(ledgerId, accountId, openingDate, limit)`，返回 `TransactionPage`。

新建的账户 `sortOrder` 取账本里现有账户（含已归档）的最大值加 1，没有账户时是 0。`update` 先锁账户；类型和币种与原来相同时不调 `changeTypeAndCurrency`，期初余额和期初日期与原来相同时不调 `changeOpening`（所以已归档的账户只改名称也能通过）；账户有交易而币种变了、或者类型换成或换出信用卡时抛 `ACT_TYPE_OR_CURRENCY_LOCKED`；没有交易的账户改币种时要还是账本启用的币种，否则抛 `ACT_CURRENCY_NOT_ENABLED`；已归档的账户改期初时抛 `ACT_ARCHIVED`。

- **要写的测试**：
  - `AccountServiceTest`（Mockito）：用例之间的编排——权限判定的调用、`hasTransactions` 的来源、`details` 的组装。
  - `AccountControllerValidationTest`（MockMvc 的独立环境加 `GlobalExceptionHandler`）：ACT-I16、ACT-I16a。
  - `AccountEndpointsIntegrationTest`（`@IntegrationTest`，照 `ledger/LedgerEndpointsIntegrationTest` 的写法）：ACT-I01 到 ACT-I49（含 I06a、I16a、I33a、I37a）。其中 ACT-I42 只写账户接口的断言，`GET /transactions?accountId=` 的那一句到 Task 6 再补。ACT-I06、ACT-I07、ACT-I32、ACT-I42 里需要交易的，用 `TransactionRepository` 直接造数据（交易的接口在 Task 6）。
  - 给测试支撑 `TestAccounts` 加 `createAccount(…)`（直接用 `Account.create` 加仓储，不经接口），后面的集成测试都用它造账户。
- **怎么验证**：`./gradlew test --tests '*Account*'` 输出 `BUILD SUCCESSFUL`；`./gradlew exportOpenApi` 之后 `git diff services/api/openapi.json` 只多出这 6 个接口；`./gradlew spotlessApply check`。
- **步骤**：
  - [ ] 写 `AccountServiceTest`，跑，确认失败
  - [ ] 实现 DTO 和 `AccountService`，跑到通过
  - [ ] 写 `AccountControllerValidationTest`，跑，确认失败；实现 Controller，跑到通过
  - [ ] 写 `AccountEndpointsIntegrationTest`，跑，确认失败；补实现，跑到通过
  - [ ] `OpenApiContractTest` 的清单加上 6 个接口（`@DisplayName` 里的数量文案跟着改）；`./gradlew exportOpenApi`；跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增资金账户的接口`

### Task 6：记账的应用服务和接口

- **改哪些文件**：
  - 新建 `bookkeeping/application/TransactionService.java`、`application/dto/RecordTransactionRequest.java`、`TransactionResponse.java`、`TransactionListResponse.java`、`RecordTransactionResult.java`（新建或存下结果）
  - 新建 `bookkeeping/api/TransactionController.java`、`RecordRawBody.java`（标记注解）、`RawBodyCachingAdvice.java`（`RequestBodyAdvice`，把原始的请求正文留在请求属性里，给指纹用）
  - 修改 `bookkeeping/domain/IdempotencyGateway.java`、`infrastructure/persistence/JdbcIdempotencyAdapter.java`（`storeResponse` 改成传对象，单独一次提交）、`ledger/application/LedgerAccessService.java`（加两个权限方法）
  - 修改 `shared/api/OpenApiContractTest.java`（加 5 个）、`services/api/openapi.json`
  - 测试 `bookkeeping/application/TransactionServiceTest.java`、`bookkeeping/api/TransactionControllerValidationTest.java`、`TransactionEndpointsIntegrationTest.java`
- **用到的接口**：Task 2 到 Task 4 的产出；`currency/application/CurrencyQueryService.decimalsOf(code)`（按资金账户的币种取小数位，传给领域服务）；`LedgerAccessService` 的 `requireRead`（读）、`requireRecordTransaction`（记）、`requireModifyTransaction`（改和删；后两个这个任务照 Task 5 的 `requireManageAccount` 新增）；`AccountService` 不在这里调用，直接用仓储（同一个模块）。
- **产出的接口**：

```java
public class TransactionService {
  public RecordTransactionResult record(UUID userId, UUID ledgerId, RecordTransactionRequest request, String idempotencyKey,
      String method, String path, String rawBody);   // 后三个是指纹的输入，由 Controller 传来；结果是“新建的交易”或“存下的状态码和正文”
  public TransactionResponse update(UUID userId, UUID ledgerId, UUID transactionId, RecordTransactionRequest request);
  public TransactionResponse get(UUID userId, UUID ledgerId, UUID transactionId);       // 已删除的和不存在都是 NOT_FOUND
  public TransactionListResponse list(UUID userId, UUID ledgerId, UUID accountId, int page, int pageSize);
  public void delete(UUID userId, UUID ledgerId, UUID transactionId);
}
// RecordTransactionRequest：type @NotNull；amount @NotNull @Positive；accountId（收入、支出的资金账户）；
//   fromAccountId、toAccountId（转账的两个账户，名字和技术设计 2.2 节、用例一致）；categoryId；
//   transactionDate @NotNull；note @Size(max = 200)；小数用 BigDecimal 接收（字符串和数字都接受，F-001 已有先例）。
//   accountId、fromAccountId、toAccountId、categoryId 都不加 @NotNull：必填与否取决于类型，由应用服务判。
// TransactionController：POST 的方法多一个参数 @RequestHeader(value = "Idempotency-Key", required = false) String key；
//   另外带 HttpServletRequest，取 RawBodyCachingAdvice 留在请求属性里的原始正文。方法、路径由 Controller 自己给
//   （"POST" 和拼上账本标识的路径常量，不从请求里取）；应用层不依赖 Jackson、接口层不碰领域层，所以正文在接口层截下来传进去。
// 重复请求返回存下的正文时 Content-Type 是 application/json（返回 String 时 Spring 默认是 text/plain）。
```

  `record` 的顺序：`requireRecordTransaction` → 幂等键为空抛 `VALIDATION_FAILED`（`REQUIRED`）、不是严格写法的 UUID 抛 `VALIDATION_FAILED`（`INVALID_FORMAT`；用正则按 36 个字符、固定位置的连字符、五段十六进制判断——`UUID.fromString` 在这个 JDK 上接受 `"1-1-1-1-1"` 这样的写法）→ 原始正文是空抛 `IllegalStateException`（程序错误，不能静默算成空正文的指纹）→ `tryReserve`，没插进去就读 `findStored`：指纹相同返回存的结果，不同抛 `IDEMPOTENCY_KEY_REUSED`（`GlobalErrorCode`，409）→ 锁账户（`findAllForUpdate`）→ 取分类 → 组装交易、调领域服务 → 保存 → 组装响应并 `storeResponse`。所有步骤在同一个事务里；返回存的结果时不再做业务。小数位用 `CurrencyQueryService.decimalsOf(账户的币种)` 取。

条件必填由应用服务判：转账缺 `fromAccountId` 或 `toAccountId`、收入支出缺 `accountId` 或 `categoryId`，抛 `VALIDATION_FAILED`（`REQUIRED`，`field` 写缺的那个）。

`update` 的顺序：`requireModifyTransaction` → 取交易（空或已删除是 404）→ 类型和原来不同抛 `TXN_TYPE_IMMUTABLE`（在条件必填之前：改成转账的请求本来就缺转入账户，错误得是类型不能改）→ 条件必填 → 锁改前和改后涉及的账户（合起来、去重，一次 `findAllForUpdate`）→ 取改后引用的账户和分类的快照 → 记下改动前的引用（`change` 改的是同一个实例）→ `change(…, now)` → `checkForChange(改后的交易, 改动前的只读副本, …)`（只有改动了的引用才查“能不能用”；领域服务的第一个参数要是改动后的交易，所以先 `change` 再检查，检查不过时事务回滚、不会写库）→ 保存 → 组装响应。

- **要写的测试**：
  - `TransactionServiceTest`（Mockito）：幂等的四条分支（TXN-I24、TXN-I25、TXN-I28 的编排）、锁的调用顺序、`hasTransactions` 无关。
  - `TransactionControllerValidationTest`：TXN-I14、TXN-I17、TXN-I23 的参数校验部分。
  - `TransactionEndpointsIntegrationTest`：TXN-I01 到 TXN-I50（没有 I10；含 I09a、I14a、I46a）、TXN-I59、TXN-I60，再加 ACT-I42 里 `GET /transactions?accountId=` 的断言；TXN-I29 用两个线程。
  - 给 `TestAccounts` 加 `recordIncome(…)`、`recordExpense(…)`、`transfer(…)`（直接用聚合加仓储，过一遍领域服务），Task 7、Task 8 的测试用它们造数据。
- **怎么验证**：`./gradlew test --tests '*Transaction*'` 输出 `BUILD SUCCESSFUL`；`./gradlew exportOpenApi`；`./gradlew spotlessApply check`。
- **步骤**：
  - [ ] 写 `TransactionServiceTest`，跑，确认失败
  - [ ] 实现 DTO 和 `TransactionService`，跑到通过
  - [ ] 写 `TransactionControllerValidationTest`，跑，确认失败；实现 Controller，跑到通过
  - [ ] 写 `TransactionEndpointsIntegrationTest`，跑，确认失败；补实现，跑到通过
  - [ ] `OpenApiContractTest` 的清单加上 5 个接口（`@DisplayName` 里的数量文案跟着改）；`./gradlew exportOpenApi`；跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增记一笔、转账和流水编辑删除的接口`

### Task 7：分类的只读接口和记账的默认值

- **改哪些文件**：
  - 新建 `bookkeeping/application/CategoryQueryService.java`、`application/dto/CategoryResponse.java`、`TransactionDefaultsService.java`、`application/dto/TransactionDefaultsResponse.java`
  - 新建 `bookkeeping/api/CategoryController.java`；修改 `bookkeeping/api/TransactionController.java`（加 `GET /transaction-defaults`）
  - 修改 `CategoryRepository`（加 `List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status)`）及实现
  - 修改 `shared/api/OpenApiContractTest.java`（加 2 个）、`services/api/openapi.json`
  - 测试 `bookkeeping/api/CategoryEndpointsIntegrationTest.java`、`TransactionDefaultsIntegrationTest.java`
- **产出的接口**：

```java
public class CategoryQueryService { public List<CategoryResponse> listActive(UUID userId, UUID ledgerId); }
public class TransactionDefaultsService {
  public TransactionDefaultsResponse current(UUID userId, UUID ledgerId);   // 决策 07：从最近一笔推导；上次使用的账户已归档或没有记录时退到排序最前的正常现金账户、分类为 null；没有可用的账户时账户也是 null
}
```

- **要写的测试**：`CategoryEndpointsIntegrationTest`：TXN-I51 到 TXN-I54；`TransactionDefaultsIntegrationTest`：TXN-I52、TXN-I53、TXN-I55、TXN-I55a、TXN-I56 到 TXN-I58、TXN-I58a。
- **怎么验证**：`./gradlew test --tests '*Category*' --tests '*TransactionDefaults*'`；`./gradlew exportOpenApi`；`./gradlew spotlessApply check`。
- **步骤**：
  - [ ] 写两个集成测试，跑，确认失败
  - [ ] 实现两个服务、Controller 和仓储方法，跑到通过
  - [ ] `OpenApiContractTest` 的清单加上 2 个接口（`@DisplayName` 里的数量文案跟着改）；`./gradlew exportOpenApi`；跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增分类的只读接口和记账的默认值`

### Task 8：清除已删除的交易和过期的幂等键

- **改哪些文件**：新建 `bookkeeping/application/TransactionMaintenanceJobs.java`；修改 `TransactionRepository`（加 `int deleteDeletedBefore(Instant threshold, int limit)`，按批删）及实现、`IdempotencyGateway`（`deleteOlderThan` 加 `limit`）及 `JdbcIdempotencyAdapter`；测试 `bookkeeping/application/TransactionMaintenanceJobsTest.java`；`IdempotencyAdapterIntegrationTest` 里调旧签名的用例跟着改，并改成只断言自己的行（它原来断言全局的删除行数，共享的测试库里别的用例留下的行会污染它）。
- **用到的接口**：`account/application/AccountMaintenanceJobs` 的写法（`@Scheduled(cron = …, zone = "Asia/Shanghai")`、注入的 `Clock`）；`IdempotencyGateway.deleteOlderThan`。
- **产出的接口**：

```java
public class TransactionMaintenanceJobs {
  @Scheduled(cron = "0 7 4 * * *", zone = "Asia/Shanghai")
  public void purgeDeleted() {}     // 循环按批删除时间早于 now − 30 天的交易和超过 24 小时的幂等键，每批一个事务
}
```

  30 天和 24 小时写成常量（GR-18、接口设计 6.3）。分批删（每批 1000 行），每批一个事务：事务按批开在仓储和适配器里（`TransactionTemplate`，照 `CategoryRepositoryImpl.saveAll` 的写法），`purgeDeleted` 自己不加 `@Transactional`，只负责循环到一批删了 0 行为止（和 `AccountMaintenanceJobs` 的分工一样：任务只编排，事务边界在下面）。JPQL 的批量删除没有 `limit`，交易的按批删除用原生的 `@Modifying` 查询（子查询按标识排序、`limit` 截断）；这个版本（Hibernate 7.4）的原生查询可以直接绑定 `Instant`。
- **要写的测试**：`TransactionMaintenanceJobsTest`（Testcontainers）：TXN-D09（含正好 24 小时的边界行），另加三条：没删除的交易不动；超过一批（1001 行）时循环到删完；cron 和时区的断言。
- **怎么验证**：`./gradlew test --tests '*MaintenanceJobs*'`；`./gradlew spotlessApply check`。总体架构第 5 章的登记在 Task 16。
- **步骤**：
  - [ ] 写 `TransactionMaintenanceJobsTest`，跑，确认失败
  - [ ] 实现任务和删除的查询，跑到通过
  - [ ] 跑 `./gradlew spotlessApply check`
  - [ ] 提交：`feat(api): 新增清除已删除交易和过期幂等键的定时任务`

### Task 9：接口服务的收尾：契约、架构、F-001 延后的三件事

- **改哪些文件**：
  - 修改 `shared/api/ApiEndpointsIntegrationTest.java`（接口的总清单，如果有）
  - 修改五个实体：`ledger/domain/Ledger.java`、`EnabledCurrency.java`、`LedgerSelection.java`、`bookkeeping/domain/Category.java`、`account/domain/User.java`。它们都在 `@PostLoad` 里 `clock = new MicrosecondClock(Clock.systemUTC())`，绕过注入的时钟，测试里控制不了它们修改时的时间戳（F-001 遗留 5 点名了中间三个，前后两个是同一个缺陷，一起改，免得留下两套写法）。改法和新实体一样（全局约束的“时间”一条）：去掉 `clock` 字段，`@PrePersist`、`@PreUpdate` 不再取时间（照 `Session` 只留“已保存”的标记），工厂方法和每个修改方法带 `now`；调用它们的应用服务和测试跟着改。**不要照 `Ledger` 现在的写法改，它自己就是这个缺陷**
  - 修改 `ledger/application/LedgerAccessService.java`、`LedgerService.java`、`ledger/api/LedgerController.java`（权限判定和账本详情里多余的查询，见下面的步骤）
  - 测试相应加（五个实体的时间戳测试；查询次数的测试，见下面）
- **要写的测试**：五个实体各自的时间戳用例（工厂写两个时间戳，修改后 `updatedAt` 等于传入的 `now`；修改方法传空的 `now` 被拦下）；一条集成用例：用 `TestClock` 把时间拨到 T1 后建账号，断言 `users`、`ledgers`、`ledger_currencies`、`categories` 四张表的 `created_at` 都是 T1（账本和分类在这个 feature 里没有修改方法，改不到 `updated_at`，创建时间等于拨到的时刻同样证明它们不绕过注入的时钟）；拨到 T2 改一次当前选择，断言 `ledger_selections` 的 `created_at`、`updated_at` 都是 T2。查询次数：`LedgerAccessServiceTest`（已存在）加“判一次权限只查一次账本”（它用的是手写的仓储替身，给替身加 `findById` 的计数，不用 Mockito）；账本详情“一次请求只查一次”写在 `LedgerEndpointsIntegrationTest` 里，用 `@MockitoSpyBean` 包住 `LedgerRepository` 核对（这个注解在依赖的 spring-test 7.0.12 里有，2026-12-27 核实；要是和现有的测试基类合不来，就换办法并在报告里说明）。`LedgerServiceTest` 这个类现在不存在，`getLedgerFor` 由集成测试的查询次数用例覆盖。
- **怎么验证**：`./gradlew spotlessCheck check jacocoTestReport`：全部通过；`build/test-results/test/*.xml` 用 glob 统计（文件名可能带主机前缀），0 失败；JaCoCo 领域层每个类的分支覆盖率不低于 90%（`bookkeeping.domain` 新增的类也在内）。
- **步骤**：
  - [ ] 核对 `OpenApiContractTest` 的清单：一共 23 个接口（F-001 的 10 个加这个 feature 的 13 个）；`./gradlew exportOpenApi` 后没有差异
  - [ ] 五个实体的时钟：先写失败的测试，再改实体和调用它们的应用服务，跑到通过
  - [ ] 多余的查询：先写失败的测试，再改。两处：`LedgerAccessService.canAccess` 取到账本之后又调 `roleOf(userId, ledgerId)`，后者再查一次账本——改成用已经取到的账本调私有的 `roleIn`，每次权限判定从两次查询变成一次（所有接口都受益）；账本详情 `LedgerController.detail` 里 `requireRead` 和 `getLedger` 各查一次——给 `LedgerAccessService` 加一个“判权限并返回账本”的方法（判定仍然只在这个类里做），`LedgerService` 加一个接收 `userId` 的方法（比如 `getLedgerFor(userId, ledgerId)`）用它一次取到账本，Controller 的 `detail` 改调这一个方法；原来的 `getLedger(ledgerId)` 不动，留给模块内的调用方（Task 5 的 `AccountService` 用它取启用的币种）。实现时如果有更顺手的写法，在报告里说明
    （执行时的调整：两个公开方法里的权限判定收成一个私有的 `allows(ledger, userId, permission)`，评审时发现它逐字重复；`roleOf` 改完后主代码里没有调用方，评审后删掉，F-004 需要的角色查询到时按真实的形状重新加；`LedgerSelectionService` 原来没有注入时钟，给它加了 `Clock`）
  - [ ] 跑 `./gradlew spotlessCheck check jacocoTestReport`
  - [ ] 提交（两次，各自一件事）：`refactor(api): 统一五个实体取时间的写法`、`perf(api): 去掉账本权限判定和详情里多余的查询`

## 5. 前端

### Task 10：前端的公共件：图标、金额的格式化、“今天”

- **改哪些文件**：
  - 修改 `apps/web/package.json`、`pnpm-lock.yaml`（加 `@ant-design/icons` 6.3.4）
  - 新建 `lib/format-amount.ts`、`lib/ledger-date.ts`、`features/accounts/account-icons.tsx`
  - 新建 `components/form.module.css`（表单上方提示的公共边距；和 `PublicLayout.module.css` 一样放在 `components` 里，不新建 `styles/` 目录；F-001 遗留 7 写的是六处，现在剩五处，就是下面这五个文件）；修改 `app/(app)/change-password/page.tsx`、`features/auth/components/ForgotPasswordForm.tsx`、`LoginForm.tsx`、`RegisterForm.tsx`、`features/account-settings/components/ChangePasswordForm.tsx`（五处 `Alert` 的内联边距换成这个类）
  - 运行 `pnpm gen:api`（接口服务的 `openapi.json` 在 Task 9 之后是完整的），提交 `src/lib/api/types.gen.ts`
  - 测试 `lib/format-amount.test.ts`、`lib/ledger-date.test.ts`、`features/accounts/account-icons.test.tsx`
- **产出的接口**：

```ts
export function formatAmount(amount: string, options?: { sign?: "auto" | "never" }): string; // "1234.5" → "1,234.50"
export function todayInLedgerZone(now: Date = new Date()): string;                          // "YYYY-MM-DD"，Asia/Shanghai
export type AccountTypeValue = AccountResponse["type"];               // 契约里账户类型的枚举没有单独命名，从响应的类型里取
export type AccountIconKey = /* 预置图标集的键，从 as const 的对象取 */;
export const ACCOUNT_ICONS: Record<AccountIconKey, ReactNode>;       // 预置的图标集；只能从客户端的模块树里引入
export function defaultIconFor(type: AccountTypeValue): AccountIconKey;
```

（执行时补充：`formatAmount` 不加币种的符号，负号用 ASCII 的 `-`，解析不了或不是有限数（`"NaN"`、`"Infinity"`）都显示占位符 `"—"`；`@ant-design/icons` 的入口在模块顶层用了 `createContext`、包里没有 `"use client"`，所以图标集所在的文件只能被客户端组件或它们的子树引入。）

- **要写的测试**：`format-amount.test.ts`（WEB-U04，表驱动）；`ledger-date.test.ts`（WEB-U18）；`account-icons.test.tsx`（每种类型都有默认图标，键都在集合里）。
- **怎么验证**：`pnpm install`（锁文件更新）；`pnpm format && pnpm lint && pnpm typecheck && pnpm test`；`pnpm audit --audit-level high --registry=https://registry.npmjs.org` 退出码 0。
- **步骤**：
  - [ ] 加依赖，`pnpm install`，确认 `@ant-design/icons` 解析到 6.3.4、锁文件只多直接的引用
  - [ ] 写三个测试，跑，确认失败；实现三个文件，跑到通过
  - [ ] 抽公共的边距样式，改五处
  - [ ] `pnpm gen:api`；跑全套检查
  - [ ] 提交（三次，各自一件事）：`build(web): 声明图标包为直接的依赖`；`refactor(web): 抽出 Alert 的公共边距并替换五处内联写法`；`feat(web): 新增金额格式化、账本时区的今天和账户图标集`（重新生成的 `types.gen.ts` 随这一条）

### Task 11：首页的账户总览

- **改哪些文件**：修改 `app/(app)/page.tsx`、`features/ledger/components/LedgerOverview.tsx`（去掉“还没有资金账户”的提示）；新建 `features/accounts/components/AccountTotals.tsx`、`AccountList.tsx`、`HomeActions.tsx`、`features/accounts/account-type-names.ts`（类型的中文名）、`features/ledger/server-api.ts`（`currentLedgerId()`，服务端专用）；测试 `features/ledger/components/LedgerOverview.test.tsx`（改）、`features/accounts/components/AccountList.test.tsx`、`AccountTotals.test.tsx`、`app/(app)/page.test.tsx`、`features/ledger/server-api.test.ts`。（执行时调整：这个任务没有客户端取数，`features/accounts/api.ts` 到 Task 12 才建；账本的标识在服务端组件里读不到 `CurrentLedger` 上下文，改成 `currentLedgerId()` 取 `/ledgers` 找当前的账本。）
- **用到的接口**：`currentLedgerId()` 之后 `serverRequest<AccountListResponse>("/ledgers/{ledgerId}/accounts")`（不带 `includeArchived`）；`formatAmount`；`ACCOUNT_ICONS`、`defaultIconFor`。
- **要写的测试**：WEB-U01、WEB-U02、WEB-U03（WEB-U02 的断言拆到 `AccountTotals`、`AccountList`）。
- **怎么验证**：`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 实现三个组件并接进首页，跑到通过
  - [ ] 跑全套检查
  - [ ] 提交：`feat(web): 新增首页的账户合计、列表和记账入口`

### Task 12：账户管理、添加和编辑账户

- **改哪些文件**：新建 `app/(app)/accounts/page.tsx`、`accounts/new/page.tsx`、`accounts/[accountId]/edit/page.tsx`；新建 `features/accounts/components/AccountManageList.tsx`、`ArchivedAccounts.tsx`、`AccountForm.tsx`；新建 `features/accounts/api.ts`（Task 11 没有客户端取数，没有建它）；测试 `features/accounts/components/AccountForm.test.tsx`、`AccountManageList.test.tsx`、三个页面各自的 `page.test.tsx`。（执行时补充：从 Task 11 的账户列表里抽出共用的一行 `AccountListItem.tsx`，首页和账户管理都用；三个测试文件里逐字重复的造数工厂抽到 `test-fixtures.ts`；最低还款额比例在表单里按百分比输入、提交时换算成接口要的比例；`ACT_OPENING_DATE_AFTER_TRANSACTIONS` 的明细显示在表单上方、`ACT_NAME_DUPLICATE` 落到名称下面，这两个码由表单自己处理，不走 `applyApiErrorToForm`。）
- **用到的接口**：`apiClient.post`、`put`；`applyApiErrorToForm(form, error, FIELDS)`（F-001 的写法）；`router.refresh()`、`router.push`。页面组件的属性用 Next 生成的 `PageProps<'/accounts/[accountId]/edit'>`，`params` 是 Promise，要 `await`（和 F-001 的 `change-password/page.tsx` 里 `await searchParams` 一样，Next 16.5.3 生成的类型在 `.next/types/routes.d.ts`）。
- **要写的测试**：WEB-U13 到 WEB-U17。
- **怎么验证**：`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 实现页面和表单，跑到通过
  - [ ] 跑全套检查
  - [ ] 提交：`feat(web): 新增账户管理、添加和编辑账户的页面`

### Task 13：流水列表、详情、编辑和删除

- **改哪些文件**：新建 `app/(app)/transactions/page.tsx`、`transactions/[transactionId]/page.tsx`；新建 `features/transactions/components/TransactionList.tsx`、`TransactionPagination.tsx`、`TransactionDetail.tsx`、`TransactionForm.tsx`（编辑已有的一笔；记一笔的表单在 Task 14 另写，两者可以共用字段的组件）、`features/transactions/api.ts`；测试 `features/transactions/components/TransactionList.test.tsx`、`TransactionDetail.test.tsx`；修改 `features/app-shell/components/AppShell.tsx`（导航加“流水”“账户”，到这里两个页面都有了）。（执行时补充：`TransactionList` 渲染 antd 的 `Listy`、`itemRender` 是函数属性，所以标成客户端组件；分页由它在内部渲染，带账户筛选时翻页保留 `accountId`。新建了没点名的 `TransactionFields.tsx`（两个下拉、选项的组装、金额和日期的校验规则，Task 14 的记一笔表单复用）、`TransactionAmount.tsx`、`transaction-type-names.ts`、流水这边的 `test-fixtures.ts`、`src/lib/amount-rules.ts`（金额的校验规则从 `AccountForm` 里抽出来，账户表单和流水表单共用）和两个页面的测试。账本里没有流水和这一页没有流水是两种空：前者显示“还没有流水”和记一笔的入口，后者（比如越界的页码）显示“这一页没有流水”、分页照常。）
- **用到的接口**：`serverRequest<TransactionListResponse>(…)`（列表在服务端取，`await searchParams` 里读 `page`）；`apiClient.put`、`delete`；详情页用 `PageProps<'/transactions/[transactionId]'>`，`await params`。
- **要写的测试**：WEB-U10、WEB-U11、WEB-U12、WEB-U19（流水列表页和账户管理页的登录保护，直接断言 `requireUser()` 的重定向结果，照 F-001 的 WEB-U14）。（执行时调整：重定向的目标由 F-001 的 `auth.test.ts` 锁着，页面级测试断言的是页面先调了 `requireUser()`。）
- **怎么验证**：`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 实现列表、分页、详情，外壳的导航加上“流水”“账户”，跑到通过
  - [ ] 跑全套检查
  - [ ] 提交：`feat(web): 新增流水列表和流水的编辑、删除`

### Task 14：记一笔和转账

- **改哪些文件**：新建 `app/(app)/transactions/new/page.tsx`、`app/(app)/transfers/new/page.tsx`；新建 `features/transactions/components/RecordTransactionForm.tsx`、`TransferForm.tsx`、`features/transactions/idempotency-key.ts`；扩展 `features/transactions/api.ts`；测试 `features/transactions/components/RecordTransactionForm.test.tsx`、`TransferForm.test.tsx`。（执行时补充：`apiClient.post` 加了可选的第三个参数 `{ headers }`（`src/lib/api-client.ts` 和它的测试）；金额的校验规则在 `TransactionFields.tsx` 的 `amountRules()` 里改写，编辑表和记一笔共用；`src/lib/amount-rules.ts` 的 `positiveAmount` 改成对负数也比较；另有两个页面的测试。）
- **用到的接口**：选项在服务端组件里并行取 `GET /accounts`（客户端只留正常的现金账户）、`GET /categories`、`GET /transaction-defaults`；`apiClient.post` 带请求头 `Idempotency-Key`（`apiClient` 现在的方法如果不支持自定义请求头，加一个可选参数，报告里说明）；`todayInLedgerZone`；`decimal.js` 只在校验小数位时用。（执行时调整：转账页没有分类字段，只取账户和默认值两个接口；金额的格式用正则和两个按顺序判断的校验器判，`decimal.js` 只用在“大于 0”的比较上。金额的提示按 WEB-U06 是三种，所以规则是五条有顺序的：空、不是数字、整数位超过 15 位、小数位多于两位、不大于 0，每条输入只报命中的第一条（`validateFirst`）。类型的切换用 `Radio.Group` 的按钮样式，端到端的用例按单选按钮的角色点得到。）
- **要写的测试**：WEB-U05 到 WEB-U09、WEB-U09a。
- **怎么验证**：`pnpm format && pnpm lint && pnpm typecheck && pnpm test && pnpm build`。
- **步骤**：
  - [ ] 写测试，跑，确认失败
  - [ ] 实现两个表单和页面，跑到通过
  - [ ] 跑全套检查
  - [ ] 提交：`feat(web): 新增记一笔和转账的页面`

### Task 15：端到端用例

- **改哪些文件**：新建 `apps/web/e2e/accounts.spec.ts`；修改 `apps/web/e2e/support.ts`（加 `createAccountThroughApi(request, account)`、`idempotencyKey()`）。（执行时调整：整条分支评审之后删掉了 `idempotencyKey()`——计划里写多了：四条用例都在页面上提交、幂等键由页面自己生成，没有任何用例经接口提交，零使用方的导出不留。）
- **要写的测试**：E2E-11（标 `@smoke`，进冒烟）、E2E-12、E2E-13、E2E-14。每条自己注册账号（用 `uniqueUsername`），不共用。（执行时补充：用例表里 E2E-12 的“在流水列表里点删除”落在详情页；金额按页面的渲染带千分位；余额的断言绑到账户的那一行。antd 的控件在真浏览器里的操作方式写进了用例的注释：单选按钮点包着它的 `label`，一页有两个下拉时按字段限定选项的列表。`idempotencyKey()` 加了但没有用例用到（评审后删掉，见上一条）。`support.ts` 文件头关于账号来源的注释跟着改了。）
- **怎么验证**：本机起开发库和接口服务的 jar，`pnpm build && pnpm start` 由 Playwright 自己起；`pnpm exec playwright test e2e/accounts.spec.ts` 四条都通过；再跑整套 `pnpm test:e2e`（F-001 的 11 条不回归）。
- **步骤**：
  - [ ] 写四条用例，跑，确认失败（页面的入口还没有数据时……实际 Task 11 到 14 做完后应当直接通过；先跑一遍看结果）
  - [ ] 补辅助方法，跑到通过
  - [ ] 跑整套端到端
  - [ ] 提交：`test(web): 新增记第一笔账、日常记账和转账的端到端用例`

## 6. 文档与收尾

### Task 16：文档同步

- **前置条件**：技术设计第 6 章的清单已由产品负责人确认（2026-12-27）。
- **改哪些文件**：`docs/technical/总体架构.md`（第 5 章的定时任务表加清除任务；3.7 节核对）、`数据模型.md`（3.4 节用户级的表加 `idempotency_keys`；3.7 节交易的逻辑删除带 `deleted_by`；第 4 章的说明、第 5 章的索引）、`接口契约.md`（第 3 章、第 5 章）、`安全设计.md`（第 11 章、第 5 章）、`技术选型记录.md`（T-22 补图标包）、`standards/代码规范.md`（4.5 节金额的输入和显示）、`docs/product/问题与澄清记录.md`（新增一条，写明这次清单里的取舍，编号用当时的下一个）、`services/api/README.md`、`apps/web/README.md`、`CLAUDE.md`、`features/README.md`。
- **怎么验证**：`python3 scripts/check-docs.py > /tmp/check-docs.out 2>&1; rc=$?; tail -2 /tmp/check-docs.out`（退出码单独取）四项核对通过。
- **执行时的补充**：`features/README.md` 核对后不用改；3.7 节记一笔的走法按实现把权限判定挪到应用服务的入口（Bean Validation 之后、预留幂等键之前）；九个来源的枚举名写进这个 feature 自己的技术设计（1.3 节）；清单之外发现的出入（《数据模型》3.7 节关于唯一约束的半句、`services/api/README.md` 里样例模块的旧时钟写法）记在执行记录里，等产品负责人确认。
- **步骤**：
  - [ ] 按清单逐份改，每份改完核对引用
  - [ ] 跑 `check-docs.py`
  - [ ] 提交：`docs: 按 F-002 的实现同步技术文档、规范和澄清记录`

### Task 17：收尾：整条分支的评审、执行记录、测试与验收、PR

- **做什么**：
  - 整条分支的评审按范围拆开（接口服务的账户和交易、前端、横切面），每个评审者一份“之前延后的事项”清单；修复后复审。
  - 执行记录补“整条分支的评审”一节；测试与验收写结果（接口服务的用例数和覆盖率、前端、端到端、文档核对）、验收标准到结果的对照、遗留问题；手工验收按 MAN-11 到 MAN-20 逐条列出要点和预期的结果，留给产品的负责人填实际的结果；名片的状态改为“测试中”；`features/README.md` 的索引、根 README 和 CLAUDE.md 的进度。
  - 开 PR：标题 `feat: 实现 F-002 资金账户与记账`，描述按[评审与发布](../../../standards/评审与发布.md)第 1 章，含自审的结论；四项检查通过后用 squash 合并，合并说明显式给标题和正文。
- **怎么验证**：接口服务 `./gradlew spotlessCheck check jacocoTestReport`；前端 `pnpm format:check && pnpm lint && pnpm typecheck && pnpm test && pnpm build`、`pnpm audit --audit-level high --registry=https://registry.npmjs.org`；`pnpm test:e2e`；`python3 scripts/check-docs.py`；合并之后盯 `main` 上的全量运行。
- **步骤**：
  - [ ] 两个代码库的全量检查
  - [ ] 整条分支的评审、修复、复审
  - [ ] 执行记录和测试与验收
  - [ ] 推送、开 PR、等四项检查、合并、盯 `main` 的全量运行
- **执行时的补充**（2026-12-27）：整条分支的评审拆成四路（接口服务的测试单独一路）；两路修复之后，控制者在真实浏览器里又发现一处评审没照到的缺陷（接口读出来的金额带着列的小数位，编辑表单预填后被自己的校验拦下），前端做了第二轮修复。新增用例 ACT-I50、ACT-I51、TXN-I61 到 TXN-I64、WEB-U01a，E2E-12 补一步。名片的状态和几处进度在合并之后单独提交（照 F-001 的做法），不在分支上先改。细节见执行记录的 Task 17。
