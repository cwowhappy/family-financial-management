package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestLogs;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 清除已删除交易和过期幂等键的定时任务（GR-18；接口设计第 6 章第 3 条；设计 1.4 节末尾）。 用例是 TXN-D09（test-cases/记账.md），另加控制者补的三条：
 * 没删除的交易不动、“超过一批”循环到删完、cron 和时区。
 *
 * <p>行用真的服务和 {@link TestAccounts} 建出来，删除时间和键的创建时间要落在保留期的两侧—— 交易按聚合的 {@code delete} 传时刻，键用 {@code
 * JdbcTemplate} 直接插行。 应用的时钟被 {@code TestClock} 固定住（“现在”用整秒的时刻，边界那一行在微秒和纳秒的运行器上都是精确的 {@code now − 30
 * 天}），清理的阈值从固定的“现在”算，断言才稳定。 测试库是共享的，断言只看自己造的那几行（按账本、按用户数行），不断言全局的删除行数。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionMaintenanceJobsTest extends AbstractIntegrationTest {

  /** 用例里的“现在”：整秒的时刻，边界的删除时间（{@code now − 30 天}）跨运行器都精确。 */
  private static final Instant NOW = Instant.parse("2026-06-15T04:07:00Z");

  /** 期初日期：早于全部用例的交易日期。 */
  private static final LocalDate OPENING_DATE = LocalDate.of(2026, 5, 1);

  @Autowired private TransactionMaintenanceJobs maintenanceJobs;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TestAccounts testAccounts;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName(
      "删除满 30 天的交易被物理删除，边界（正好 30 天）和 29 天的还在；超过 24 小时的幂等键删了，边界（正好 24 小时）和 23 小时的还在（TXN-D09）")
  void purgeDeletesOnlyRowsOlderThanRetention() {
    TestClock.set(NOW);
    TestAccounts.TestAccount account = testAccounts.create("mnj" + TestNames.randomSuffix());
    UUID accountId = createCashAccount(account);
    UUID categoryId = presetExpenseCategory(account.ledgerId());
    UUID deleter = account.userId();

    Transaction at31Days = recordDeletedExpense(account, accountId, categoryId, deleter, 31);
    Transaction at30Days = recordDeletedExpense(account, accountId, categoryId, deleter, 30);
    Transaction at29Days = recordDeletedExpense(account, accountId, categoryId, deleter, 29);
    // 幂等键：创建时间落在 24 小时两侧（过期 25 小时、新鲜 23 小时），再加正好 24 小时的边界行；直接插行。
    // 键走的是 JdbcTemplate 的路径（和交易的 Hibernate 原生查询不是一条路），边界的严格性要单独钉住
    String expiredKey = "k-expired-" + TestNames.randomSuffix();
    String boundaryKey = "k-boundary-" + TestNames.randomSuffix();
    String freshKey = "k-fresh-" + TestNames.randomSuffix();
    insertKey(account.userId(), expiredKey, NOW.minus(Duration.ofHours(25)));
    insertKey(account.userId(), boundaryKey, NOW.minus(Duration.ofHours(24)));
    insertKey(account.userId(), freshKey, NOW.minus(Duration.ofHours(23)));

    maintenanceJobs.purgeDeleted();

    // 31 天前删除的没了；正好 30 天（边界，严格小于才删）和 29 天的还在
    assertThat(transactionExists(at31Days.getId())).as("删除 31 天的交易应被清除").isFalse();
    assertThat(transactionExists(at30Days.getId())).as("删除时间正好是 now − 30 天的交易应保留（严格小于才删）").isTrue();
    assertThat(transactionExists(at29Days.getId())).as("删除 29 天的交易应保留").isTrue();
    // 25 小时前的键删了；正好 24 小时（边界，严格小于才删）和 23 小时前的还在
    assertThat(keyExists(account.userId(), expiredKey)).as("25 小时前的键应被清除").isFalse();
    assertThat(keyExists(account.userId(), boundaryKey))
        .as("创建时间正好是 now − 24 小时的键应保留（严格小于才删）")
        .isTrue();
    assertThat(keyExists(account.userId(), freshKey)).as("23 小时前的键应保留").isTrue();
  }

  @Test
  @DisplayName("没删除的交易不动：交易日期和创建时间都在 31 天以前、deleted_at 为空的一笔，清理之后还在")
  void purgeKeepsTransactionsThatAreNotDeleted() {
    TestClock.set(NOW);
    TestAccounts.TestAccount account = testAccounts.create("mnk" + TestNames.randomSuffix());
    UUID accountId = createCashAccount(account);
    UUID categoryId = presetExpenseCategory(account.ledgerId());
    // 交易日期 2026-05-15：账本时区的“今天”（2026-06-15）的 31 天以前
    Transaction old =
        testAccounts.recordExpense(
            account.ledgerId(),
            account.userId(),
            accountId,
            categoryId,
            "7",
            LocalDate.of(2026, 5, 15));
    // created_at/updated_at 也拨到 31 天前（recordExpense 记的是造数时的时钟）
    shiftRecordedAt(old.getId(), NOW.minus(Duration.ofDays(31)));

    maintenanceJobs.purgeDeleted();

    assertThat(transactionExists(old.getId()))
        .as("没删除的交易不应被清除（条件里是 deleted_at，不是创建时间或交易日期）")
        .isTrue();
  }

  @Test
  @DisplayName("超过一批时循环到删完：1001 笔已删除的交易和 1001 行过期的键，一次 purgeDeleted 全部清零")
  void purgeLoopsUntilABatchDeletesNothing() {
    TestClock.set(NOW);
    TestAccounts.TestAccount account = testAccounts.create("mnl" + TestNames.randomSuffix());
    UUID accountId = createCashAccount(account);
    UUID categoryId = presetExpenseCategory(account.ledgerId());
    Instant deletedAt = NOW.minus(Duration.ofDays(31));
    insertDeletedTransactions(
        account.ledgerId(), accountId, categoryId, account.userId(), deletedAt, 1001);
    insertExpiredKeys(account.userId(), 1001);

    maintenanceJobs.purgeDeleted();

    // 每批 1000 行：第一批 1000、第二批 1、第三批得到 0 才停。只删一批的实现会剩下 1 行，被这里拦住
    assertThat(ledgerTransactionCount(account.ledgerId())).as("已删除的交易应全部清完").isZero();
    assertThat(userKeyCount(account.userId())).as("过期的幂等键应全部清完").isZero();
  }

  @Test
  @DisplayName("purgeDeleted 在凌晨 04:07 执行，时区是上海（设计 1.4 节）")
  void purgeDeletedRunsAtNightInShanghai() throws NoSuchMethodException {
    Scheduled scheduled =
        TransactionMaintenanceJobs.class
            .getDeclaredMethod("purgeDeleted")
            .getAnnotation(Scheduled.class);
    assertThat(scheduled.cron()).isEqualTo("0 7 4 * * *");
    assertThat(scheduled.zone()).as("定时任务的时区").isEqualTo("Asia/Shanghai");
  }

  @Test
  @DisplayName("按批清除删到转账行时，指向它的损益行连带删掉、不报外键违规，日志一条 INFO（TRF-D03）")
  void purgeDeletesTransferAndItsLinkedFxRowTogether() {
    // TRF-D03（需求 34；设计 1.4.5、3.3 节）：fk_transactions_related 带 ON DELETE CASCADE——
    // 同一条按批删除的语句删掉转账行时，指向它的损益行由数据库连带删掉（损益行自己没删除、不匹配删除条件，
    // 它的消失只能来自级联）；按 PG 的实现，同一条语句里删掉的行对语句末尾才执行的级联触发器不可见，不报外键违规
    TestClock.set(NOW);
    TestAccounts.TestAccount account = testAccounts.create("mnm" + TestNames.randomSuffix());
    UUID fromId = createCashAccount(account);
    UUID toId = createCashAccount(account);
    UUID categoryId = presetExpenseCategory(account.ledgerId());
    // 31 天前删除的转账行（两腿五列齐全）和指向它的损益行（收入 0.01、挂转入账户名下，行本身没删除）
    Transaction transfer =
        testAccounts.transfer(
            account.ledgerId(), account.userId(), fromId, toId, "10", LocalDate.of(2026, 6, 15));
    transfer.delete(NOW.minus(Duration.ofDays(31)), account.userId());
    transactionRepository.save(transfer);
    Transaction fxRow =
        Transaction.recordExchangeGainLoss(
            idGenerator.next(),
            account.ledgerId(),
            TransactionType.INCOME,
            Money.of("0.01", "CNY"),
            LocalDate.of(2026, 6, 15),
            2,
            categoryId,
            toId,
            transfer.getId(),
            null,
            Instant.now(clock));
    transactionRepository.save(fxRow);

    long infoLines;
    try (TestLogs logs = TestLogs.capturing()) {
      maintenanceJobs.purgeDeleted();
      infoLines =
          logs.events().stream()
              .filter(event ->
                  event.getLevel() == ch.qos.logback.classic.Level.INFO
                      && TestLogs.textOf(event).contains("清理已删除的交易"))
              .count();
    }

    assertThat(transactionExists(transfer.getId())).as("31 天前删除的转账行应被清除").isFalse();
    assertThat(transactionExists(fxRow.getId())).as("指向它的损益行连带消失（级联，不报外键违规）").isFalse();
    assertThat(infoLines).as("日志一条 INFO（清了多少笔，照现有任务的写法）").isEqualTo(1);
  }

  /** 造一笔已删除的交易，删除时间（和修改时间）是“现在”减给定的天数。 */
  private Transaction recordDeletedExpense(
      TestAccounts.TestAccount account,
      UUID accountId,
      UUID categoryId,
      UUID deleter,
      int daysAgo) {
    Transaction transaction =
        testAccounts.recordExpense(
            account.ledgerId(),
            account.userId(),
            accountId,
            categoryId,
            "10",
            LocalDate.of(2026, 6, 15));
    transaction.delete(NOW.minus(Duration.ofDays(daysAgo)), deleter);
    return transactionRepository.save(transaction);
  }

  /** 造一个现金账户：期初日期 {@link #OPENING_DATE}，早于全部用例的交易日期。 */
  private UUID createCashAccount(TestAccounts.TestAccount account) {
    Account created =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金" + TestNames.randomSuffix(),
            AccountType.CASH,
            null,
            "0",
            OPENING_DATE);
    return created.getId();
  }

  /** 账本里预置的第一个支出分类（批量造交易时收支要带分类）。 */
  private UUID presetExpenseCategory(UUID ledgerId) {
    return categoryRepository.findAllByLedgerIdAndStatus(ledgerId, CategoryStatus.ACTIVE).stream()
        .filter(category -> category.getType() == CategoryType.EXPENSE)
        .map(Category::getId)
        .findFirst()
        .orElseThrow();
  }

  /** 直接插一行幂等键：结果两列为空，创建和修改时间是传入的时刻。 */
  private void insertKey(UUID userId, String key, Instant createdAt) {
    OffsetDateTime at = OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC);
    jdbcTemplate.update(
        """
        INSERT INTO idempotency_keys (id, user_id, idempotency_key, request_fingerprint,
            response_status, response_body, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, '指纹', NULL, NULL, ?, ?)
        """,
        UUID.randomUUID().toString(),
        userId.toString(),
        key,
        at,
        at);
  }

  /** 批量插 {@code count} 行已删除的交易：各列满足 V0010 的检查约束和外键（账本、账户、删除人，收支带分类）。 */
  private void insertDeletedTransactions(
      UUID ledgerId, UUID accountId, UUID categoryId, UUID deleter, Instant deletedAt, int count) {
    OffsetDateTime deletedAtUtc = OffsetDateTime.ofInstant(deletedAt, ZoneOffset.UTC);
    List<Object[]> rows = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      rows.add(
          new Object[] {
            UUID.randomUUID().toString(),
            ledgerId.toString(),
            categoryId.toString(),
            accountId.toString(),
            deleter.toString(),
            deletedAtUtc,
            deleter.toString(),
            deletedAtUtc,
            deletedAtUtc,
          });
    }
    jdbcTemplate.batchUpdate(
        """
        INSERT INTO transactions (id, ledger_id, type, amount, currency_code, exchange_rate,
            base_amount, principal_amount, transaction_date, category_id, account_id,
            to_account_id, note, source, created_by, deleted_at, deleted_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'EXPENSE', 1.0000, 'CNY', 1, 1.00, NULL, DATE '2026-06-15',
            ?::uuid, ?::uuid, NULL, NULL, 'MANUAL', ?::uuid, ?, ?::uuid, ?, ?)
        """,
        rows);
  }

  /** 批量插 {@code count} 行过期（创建时间 25 小时前）的幂等键，键各不相等。 */
  private void insertExpiredKeys(UUID userId, int count) {
    OffsetDateTime createdAt =
        OffsetDateTime.ofInstant(NOW.minus(Duration.ofHours(25)), ZoneOffset.UTC);
    List<Object[]> rows = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      rows.add(
          new Object[] {
            UUID.randomUUID().toString(),
            userId.toString(),
            "k-batch-" + i + "-" + TestNames.randomSuffix(),
            createdAt,
            createdAt,
          });
    }
    jdbcTemplate.batchUpdate(
        """
        INSERT INTO idempotency_keys (id, user_id, idempotency_key, request_fingerprint,
            response_status, response_body, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, '指纹', NULL, NULL, ?, ?)
        """,
        rows);
  }

  /** 把一笔交易的创建和修改时间拨到给定的时刻。 */
  private void shiftRecordedAt(UUID id, Instant recordedAt) {
    OffsetDateTime at = OffsetDateTime.ofInstant(recordedAt, ZoneOffset.UTC);
    jdbcTemplate.update(
        "UPDATE transactions SET created_at = ?, updated_at = ? WHERE id = ?::uuid",
        at,
        at,
        id.toString());
  }

  /** 这笔交易的行还在吗（按标识数）。 */
  private boolean transactionExists(UUID id) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM transactions WHERE id = ?::uuid", Integer.class, id.toString());
    return count != null && count > 0;
  }

  /** 这个账本里交易的行数（造数只往这个账本写，清完应为 0）。 */
  private int ledgerTransactionCount(UUID ledgerId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM transactions WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    return count == null ? 0 : count;
  }

  /** 这个用户的键的行数。 */
  private int userKeyCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM idempotency_keys WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 这个用户某个键的行还在吗。 */
  private boolean keyExists(UUID userId, String key) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM idempotency_keys WHERE user_id = ?::uuid AND idempotency_key = ?",
            Integer.class,
            userId.toString(),
            key);
    return count != null && count > 0;
  }
}
