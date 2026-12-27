package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 资金账户表 {@code accounts}（迁移 V0009）的约束和仓储的读写链路。 用例是 ACT-D01（accounts
 * 的部分）、ACT-D02、ACT-D03、ACT-D04、ACT-D06、ACT-D07， 见 test-cases/资金账户.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；列和索引对照两个 CSV 的部分在 {@code
 * SchemaMatchesDesignMigrationTest}。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class AccountsMigrationTest extends AbstractIntegrationTest {

  @Autowired private AccountRepository accountRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private TransactionTemplate transactions;

  @Test
  @DisplayName("同一账本内不重名：另一个账本同名可以，已归档的账户仍占着名称")
  void nameIsUniqueWithinLedger() {
    // ACT-D02（FS-ACT-01 异常第 1 条；ux_accounts_ledger_id_name，验收 1）
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID salaryCardInP = UUID.randomUUID();
    insertAccount(salaryCardInP, ledgerP, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE");

    // 同一账本里重名被拒绝
    assertThatThrownBy(() ->
            insertAccount(
                UUID.randomUUID(), ledgerP, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_accounts_ledger_id_name");
    // 另一个账本里同名可以
    assertThatCode(() ->
            insertAccount(
                UUID.randomUUID(), ledgerQ, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE"))
        .doesNotThrowAnyException();
    // 改成已归档后再插同名仍被拒绝：已归档的账户占着名称
    jdbcTemplate.update(
        "UPDATE accounts SET status = 'ARCHIVED' WHERE id = ?::uuid", salaryCardInP.toString());
    assertThatThrownBy(() ->
            insertAccount(
                UUID.randomUUID(), ledgerP, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_accounts_ledger_id_name");
  }

  @Test
  @DisplayName("信用卡的四个条款要么都有要么都空：缺条款的信用卡、带条款的现金账户都被拒绝")
  void creditTermsAreAllPresentOrAllAbsent() {
    // ACT-D03（设计 3.2 节的 ck_accounts_credit_terms）
    UUID ledgerId = newLedger();

    assertThatThrownBy(() ->
            insertAccount(
                UUID.randomUUID(), ledgerId, "招行", "CREDIT_CARD", null, null, null, "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_accounts_credit_terms");
    assertThatThrownBy(() ->
            insertAccount(
                UUID.randomUUID(),
                ledgerId,
                "工资卡",
                "DEBIT_CARD",
                new BigDecimal("10000"),
                null,
                null,
                "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_accounts_credit_terms");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creditTermsValuesOutOfRange")
  @DisplayName("条款的四个检查约束：超出范围的值被拒绝")
  void creditTermsOutOfRangeIsRejected(
      String description,
      BigDecimal creditLimit,
      Integer statementDay,
      Integer dueDay,
      BigDecimal minPaymentRatio,
      String expectedConstraint) {
    // ACT-D04（设计 3.2 节的四个检查约束），表驱动
    UUID ledgerId = newLedger();

    assertThatThrownBy(() ->
            insertAccount(
                UUID.randomUUID(),
                ledgerId,
                "招行",
                "CREDIT_CARD",
                creditLimit,
                statementDay,
                dueDay,
                "ACTIVE",
                minPaymentRatio,
                null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining(expectedConstraint);
  }

  static Stream<Arguments> creditTermsValuesOutOfRange() {
    return Stream.of(
        arguments(
            "额度是 0", new BigDecimal("0"), 5, 25, new BigDecimal("0.1"), "ck_accounts_credit_limit"),
        arguments(
            "账单日是 29",
            new BigDecimal("10000"),
            29,
            25,
            new BigDecimal("0.1"),
            "ck_accounts_statement_day"),
        arguments(
            "还款日是 0", new BigDecimal("10000"), 5, 0, new BigDecimal("0.1"), "ck_accounts_due_day"),
        arguments(
            "比例是 1.5",
            new BigDecimal("10000"),
            5,
            25,
            new BigDecimal("1.5"),
            "ck_accounts_min_payment_ratio"),
        arguments(
            "比例是 0",
            new BigDecimal("10000"),
            5,
            25,
            new BigDecimal("0"),
            "ck_accounts_min_payment_ratio"));
  }

  @Test
  @DisplayName("删掉被引用的行被外键拒绝：有账户的账本、被 created_by 引用的用户")
  void deletingReferencedRowsIsRefused() {
    // ACT-D06（数据库规范 3.2；GR-19：不级联删除）
    UUID ledgerId = newLedger();
    insertAccount(UUID.randomUUID(), ledgerId, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE");
    assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM ledgers WHERE id = ?::uuid", ledgerId.toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_accounts_ledger_id");

    // 单独造一个用户只被 created_by 引用，删除它时断言才落在这一条外键上
    UUID creator = newUserWithoutLedger();
    insertAccount(UUID.randomUUID(), ledgerId, "备用卡", "DEBIT_CARD", null, null, creator, "ACTIVE");
    assertThatThrownBy(
            () -> jdbcTemplate.update("DELETE FROM users WHERE id = ?::uuid", creator.toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_accounts_created_by");
  }

  @Test
  @DisplayName("同一个标识不能插两行：主键拒绝；id 和 ledger_id 一起唯一")
  void sameIdInDifferentLedgersIsRejected() {
    // ACT-D07（设计 3.2 节：UNIQUE (id, ledger_id) 是交易复合外键的引用目标）
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID accountId = UUID.randomUUID();
    insertAccount(accountId, ledgerP, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE");

    assertThatThrownBy(() ->
            insertAccount(accountId, ledgerQ, "工资卡", "DEBIT_CARD", null, null, null, "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("accounts_pkey");
  }

  @Test
  @DisplayName("迁移按顺序全部成功：flyway_schema_history 里 1 到 9 都成功")
  void allMigrationsApplyInOrder() {
    // ACT-D01 的 accounts 部分（数据库规范第 5 章）：V0009 建表成功，没有失败的迁移
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT version, success FROM flyway_schema_history WHERE version IN"
                + " ('0001', '0002', '0003', '0004', '0005', '0006', '0007', '0008', '0009')"
                + " ORDER BY installed_rank");

    assertThat(rows).hasSize(9);
    assertThat(rows.stream().map(row -> String.valueOf(row.get("version"))))
        .containsExactly("0001", "0002", "0003", "0004", "0005", "0006", "0007", "0008", "0009");
    assertThat(rows).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(Boolean.TRUE));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = false", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("账户经真实的仓储保存后读回：字段一致，列表按排序和创建时间，账本之间互不可见")
  void repositoryRoundTripsAccounts() {
    // 仓储的读写链路在真实的表上走一遍：主键由应用赋值的 persist/merge、读回的排序、账本的隔离
    UUID ledgerId = newLedger();
    UUID otherLedger = newLedger();
    Instant t0 = Instant.parse("2026-06-01T00:00:00Z");
    Instant t1 = Instant.parse("2026-06-01T00:00:01Z");

    Account cash =
        Account.create(
            UUID.randomUUID(),
            ledgerId,
            "现金",
            AccountType.CASH,
            "CNY",
            null,
            0,
            Money.of("100", "CNY"),
            LocalDate.of(2026, 12, 1),
            null,
            null,
            t0);
    Account card =
        Account.create(
            UUID.randomUUID(),
            ledgerId,
            "工资卡",
            AccountType.DEBIT_CARD,
            "CNY",
            "wallet",
            0,
            Money.of("0", "CNY"),
            LocalDate.of(2026, 12, 1),
            null,
            null,
            t1);
    Account credit =
        Account.create(
            UUID.randomUUID(),
            ledgerId,
            "招行",
            AccountType.CREDIT_CARD,
            "CNY",
            null,
            2,
            Money.of("200", "CNY"),
            LocalDate.of(2026, 12, 1),
            CreditTerms.of(new BigDecimal("10000"), 5, 25, null),
            null,
            t1);
    assertThat(accountRepository.save(cash).isNew()).isFalse();
    assertThat(accountRepository.save(card).isNew()).isFalse();
    assertThat(accountRepository.save(credit).isNew()).isFalse();

    // 按标识读：字段一致；别的账本读不到（账本的隔离）
    Account loaded = accountRepository.findById(ledgerId, credit.getId()).orElseThrow();
    assertThat(loaded.getId()).isEqualTo(credit.getId());
    assertThat(loaded.getLedgerId()).isEqualTo(ledgerId);
    assertThat(loaded.getName()).isEqualTo("招行");
    assertThat(loaded.getType()).isEqualTo(AccountType.CREDIT_CARD);
    assertThat(loaded.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(loaded.getIcon()).isEqualTo("credit-card");
    assertThat(loaded.getOpeningBalance().compareTo(Money.of("200", "CNY"))).isZero();
    assertThat(loaded.getOpeningDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(loaded.getSortOrder()).isEqualTo(2);
    assertThat(loaded.getCreatedAt()).isEqualTo(t1);
    assertThat(loaded.getUpdatedAt()).isEqualTo(t1);
    assertThat(loaded.getCreditTerms()).isPresent();
    assertThat(loaded.getCreditTerms().orElseThrow().minPaymentRatio())
        .isEqualByComparingTo("0.10");
    assertThat(accountRepository.findById(otherLedger, credit.getId())).isEmpty();

    // 列表：sortOrder 相同时按创建时间排（现金和工资卡都是排序 0，现金先创建）
    List<Account> initial = accountRepository.findAllByLedgerId(ledgerId, true);
    assertThat(initial).extracting(Account::getName).containsExactly("现金", "工资卡", "招行");

    // 更新走 merge，归档的账户默认不在列表里
    card.updateDetails("新版工资卡", "wallet", 1, null, t1);
    assertThat(accountRepository.save(card).getId()).isEqualTo(card.getId());
    card.archive(t1);
    assertThat(accountRepository.save(card).getStatus()).isEqualTo(AccountStatus.ARCHIVED);

    List<Account> active = accountRepository.findAllByLedgerId(ledgerId, false);
    assertThat(active).extracting(Account::getName).containsExactly("现金", "招行");
    List<Account> all = accountRepository.findAllByLedgerId(ledgerId, true);
    assertThat(all).extracting(Account::getName).containsExactly("现金", "新版工资卡", "招行");
    assertThat(accountRepository.findAllByLedgerId(otherLedger, true)).isEmpty();
  }

  @Test
  @DisplayName("save 立即 flush：同一账本里重名的账户在 save 处就抛唯一约束的违例，不等外层事务提交")
  void saveFlushesSoDuplicateNameSurfacesInsideTheTransaction() {
    // 应用服务在 save 外捕获 DataIntegrityViolationException 翻成 ACT_NAME_DUPLICATE（FS-ACT-01 异常第 1 条），
    // 违例必须在 save 处抛出才接得住：没有 flush 时 save 正常返回，违例要等外层事务提交才冒出来，并发重名会变成 500。
    // 外层事务用 TransactionTemplate 模拟应用服务的事务，并记下 save 有没有正常返回——没有 flush 时它是 true
    UUID ledgerId = newLedger();
    Instant now = Instant.parse("2026-06-01T00:00:00Z");
    accountRepository.save(newAccount(ledgerId, "现金", now));

    AtomicBoolean saveReturned = new AtomicBoolean(false);
    assertThatThrownBy(() ->
            transactions.execute(status -> {
              accountRepository.save(newAccount(ledgerId, "现金", now));
              saveReturned.set(true);
              return null;
            }))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(saveReturned).as("save 应在 flush 时就抛出违例，不会正常返回").isFalse();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM accounts WHERE ledger_id = ?::uuid",
                Integer.class,
                ledgerId.toString()))
        .isEqualTo(1);
  }

  /** 造一个现金账户：期初 0、期初日期 2026-12-01、排序 0，创建人为空。 */
  private static Account newAccount(UUID ledgerId, String name, Instant now) {
    return Account.create(
        UUID.randomUUID(),
        ledgerId,
        name,
        AccountType.CASH,
        "CNY",
        null,
        0,
        Money.of("0", "CNY"),
        LocalDate.of(2026, 12, 1),
        null,
        null,
        now);
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = newUserWithoutLedger();
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '测试账本', 'default', 'CNY', 'ACTIVE',
            NULL, ?::uuid, ?::uuid, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        userId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return ledgerId;
  }

  /** 直接造一个用户（没有账本和会话），返回标识。 */
  private UUID newUserWithoutLedger() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "acc" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行账户：现金类型（四个条款列为空）或信用卡（条款照传入的值），币种人民币，期初 0、期初日期 2026-12-01，排序 1，创建人为空。 */
  private void insertAccount(
      UUID id,
      UUID ledgerId,
      String name,
      String type,
      BigDecimal creditLimit,
      Integer statementDay,
      UUID createdBy,
      String status) {
    insertAccount(
        id, ledgerId, name, type, creditLimit, statementDay, null, status, null, createdBy);
  }

  /** 信用卡的行：条款的四个值都显式传入。 */
  private void insertAccount(
      UUID id,
      UUID ledgerId,
      String name,
      String type,
      BigDecimal creditLimit,
      Integer statementDay,
      Integer dueDay,
      String status,
      BigDecimal minPaymentRatio,
      UUID createdBy) {
    jdbcTemplate.update(
        """
        INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
            opening_date, credit_limit, statement_day, due_day, min_payment_ratio, status,
            sort_order, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, 'CNY', 'icon', 0, DATE '2026-12-01', ?, ?, ?, ?, ?, 1, ?::uuid, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        name,
        type,
        creditLimit,
        statementDay,
        dueDay,
        minPaymentRatio,
        status,
        createdBy == null ? null : createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
