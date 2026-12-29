package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 交易表 {@code transactions}（迁移 V0010）的约束和交易仓储的读写链路。 用例是 TXN-D01 里 {@code transactions}
 * 的部分、TXN-D02、TXN-D03、TXN-D04 和 ACT-D05， 见 test-cases/记账.md 和 test-cases/资金账户.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；列和索引对照两个 CSV 的部分在 {@code
 * SchemaMatchesDesignMigrationTest}。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class TransactionsMigrationTest extends AbstractIntegrationTest {

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 底子的时刻：聚合里传入和断言时间戳用。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  private static final Instant T2 = Instant.parse("2026-06-03T00:00:00Z");

  @Test
  @DisplayName("迁移按顺序全部成功：正式目录里的每个版本在 flyway_schema_history 里都有、都成功")
  void allMigrationsApplyInOrder() throws IOException {
    // TXN-D01 的 transactions 部分（数据库规范第 5 章）：按正式目录（db/migration）里的迁移文件核对，
    // 不写死版本清单（F-002 遗留的“迁移 1 到 10”这次改掉）；不含 db/migration/test 里的 V9001
    // （Ant 的 * 不跨目录段），flyway_schema_history 里记的其余版本不在这里管
    PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    Resource[] migrations = resolver.getResources("classpath*:db/migration/V*.sql");
    List<String> expectedVersions =
        Arrays.stream(migrations)
            .map(Resource::getFilename)
            .map(name -> name.substring(1, name.indexOf('_')))
            .sorted()
            .toList();
    List<String> historyVersions =
        jdbcTemplate.queryForList(
            "SELECT version FROM flyway_schema_history ORDER BY installed_rank", String.class);

    assertThat(expectedVersions).as("正式目录里的迁移文件一个都没有，是查错了目录").isNotEmpty();
    assertThat(historyVersions).as("每个正式迁移都执行过").containsAll(expectedVersions);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = false", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("交易的列清单包含 F-002 以来的全部列名，成员档案列可空，外键和索引都在（FAM-D11）")
  void memberProfileColumnForeignKeyAndIndexExist() {
    // FAM-D11（设计 3.2 节）：原来钉死“member_profile_id 是最后一列”（F-004 测试与验收遗留第 11 条），
    // F-005 的 V0018 在它后面加列、断言当天就红——照它自己写明的口径改写成“列清单包含全部列名”的写法，不易再破；
    // member_profile_id 可空、外键 fk_transactions_member_profile 和索引 ix_transactions_member_profile_id
    // 都在；
    // 个人账本的流水这一列永远是空（家庭账本的流水带成员档案，这条断言按账本的类型收窄到个人账本）
    List<String> expectedColumns =
        List.of(
            "id",
            "ledger_id",
            "type",
            "amount",
            "currency_code",
            "exchange_rate",
            "base_amount",
            "principal_amount",
            "transaction_date",
            "category_id",
            "account_id",
            "to_account_id",
            "note",
            "source",
            "created_by",
            "deleted_at",
            "deleted_by",
            "created_at",
            "updated_at",
            "member_profile_id",
            "exchange_rate_source",
            "settled_amount",
            "to_currency_code",
            "to_amount",
            "to_exchange_rate",
            "to_base_amount",
            "conversion_rate",
            "related_transaction_id");
    List<String> actualColumns =
        jdbcTemplate.queryForList(
            "SELECT column_name FROM information_schema.columns"
                + " WHERE table_schema = current_schema() AND table_name = 'transactions'"
                + " ORDER BY ordinal_position",
            String.class);
    assertThat(actualColumns).as("transactions 的列").containsAll(expectedColumns);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns"
                    + " WHERE table_schema = current_schema() AND table_name = 'transactions'"
                    + " AND column_name = 'member_profile_id'",
                String.class))
        .as("member_profile_id 可空")
        .isEqualTo("YES");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions t JOIN ledgers l ON l.id = t.ledger_id"
                    + " WHERE l.type = 'PERSONAL' AND t.member_profile_id IS NOT NULL",
                Integer.class))
        .as("个人账本的行都是空")
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_constraint"
                    + " WHERE conname = 'fk_transactions_member_profile'"
                    + " AND conrelid = 'transactions'::regclass AND contype = 'f'",
                Integer.class))
        .as("外键 fk_transactions_member_profile 在")
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema()"
                    + " AND tablename = 'transactions'"
                    + " AND indexname = 'ix_transactions_member_profile_id'",
                Integer.class))
        .as("索引 ix_transactions_member_profile_id 在")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("引用不存在的成员档案的交易插不进去：违反 fk_transactions_member_profile（FAM-D13）")
  void transactionReferencingMissingMemberProfileIsRejected() {
    // FAM-D13（设计 3.2 节）：member_profile_id 是随机的、不存在的标识，外键拒绝；
    // 其余的引用（用户、账本、账户、分类）都是真实的，失败要落在这条外键上
    UUID ledgerId = newLedger();
    UUID accountId = UUID.randomUUID();
    UUID categoryId = UUID.randomUUID();
    insertAccount(accountId, ledgerId);
    insertCategory(categoryId, ledgerId);

    assertThatThrownBy(() ->
            insertTransaction(
                ledgerId,
                "EXPENSE",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                categoryId,
                accountId,
                null,
                UUID.randomUUID(),
                false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_member_profile");
  }

  @Test
  @DisplayName("复合外键把账户和分类圈在本账本里：跨账本的引用都被拒绝")
  void compositeForeignKeysKeepReferencesWithinLedger() {
    // TXN-D02（BR-08；数据库规范 3.3；验收 47）：A 在 P，B 在 Q；分类 cp 在 P、cq 在 Q。
    // 第一行同时是 ACT-D05（资金账户.md）：往 transactions 插一行 account_id 是 A、ledger_id 是 Q 的，被
    // fk_transactions_account_ledger 拒绝
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID accountInP = UUID.randomUUID();
    UUID accountInQ = UUID.randomUUID();
    UUID categoryInP = UUID.randomUUID();
    UUID categoryInQ = UUID.randomUUID();
    insertAccount(accountInP, ledgerP);
    insertAccount(accountInQ, ledgerQ);
    insertCategory(categoryInP, ledgerP);
    insertCategory(categoryInQ, ledgerQ);

    // account_id 是 P 的账户、ledger_id 是 Q：转出账户的复合外键拒绝
    assertThatThrownBy(() ->
            insertTransaction(
                ledgerQ,
                "EXPENSE",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                categoryInQ,
                accountInP,
                null,
                null,
                false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_account_ledger");
    // account_id 是 Q 的账户、ledger_id 是 P：同样被拒绝
    assertThatThrownBy(() ->
            insertTransaction(
                ledgerP,
                "EXPENSE",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                categoryInP,
                accountInQ,
                null,
                null,
                false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_account_ledger");
    // to_account_id 是 P 的账户、ledger_id 是 Q：转入账户的复合外键拒绝（account_id 用 Q 里合法的账户）
    assertThatThrownBy(() ->
            insertTransaction(
                ledgerQ,
                "TRANSFER",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                null,
                accountInQ,
                accountInP,
                null,
                false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_to_account_ledger");
    // category_id 是 Q 的分类、ledger_id 是 P：分类的复合外键拒绝
    assertThatThrownBy(() ->
            insertTransaction(
                ledgerP,
                "EXPENSE",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                categoryInQ,
                accountInP,
                null,
                null,
                false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_category_ledger");
    // 引用都在本账本里时可以插
    assertThatCode(() ->
            insertTransaction(
                ledgerP,
                "EXPENSE",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                LocalDate.of(2026, 12, 20),
                categoryInP,
                accountInP,
                null,
                null,
                false))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rowsViolatingOneCheck")
  @DisplayName("检查约束：每行只违反一条的插行被对应的约束拒绝")
  void checkConstraintsRejectInvalidRows(String description, TransactionRow row) {
    // TXN-D03（设计 3.2 节的 ck_transactions_*），表驱动
    UUID ledgerId = newLedger();
    UUID accountId = UUID.randomUUID();
    UUID otherAccountId = UUID.randomUUID();
    UUID categoryId = UUID.randomUUID();
    insertAccount(accountId, ledgerId);
    insertAccount(otherAccountId, ledgerId);
    insertCategory(categoryId, ledgerId);

    // type 是 REFUND 的行连 ck_transactions_by_type 的两个分支也不满足（它既不是转账也不是收入支出），
    // PostgreSQL 先报到的是后者，两条约束里任意一条拦住都算数；其余每行只有一个候选
    DataIntegrityViolationException thrown =
        catchThrowableOfType(
            DataIntegrityViolationException.class,
            () ->
                insertTransaction(
                    ledgerId,
                    row.type(),
                    row.amount(),
                    row.exchangeRate(),
                    row.baseAmount(),
                    row.principalAmount(),
                    LocalDate.of(2026, 12, 20),
                    row.withCategory() ? categoryId : null,
                    accountId,
                    row.toOtherAccount() ? otherAccountId : null,
                    null,
                    row.deletedAtOnly()));
    assertThat(thrown).as("这一行应当被拒绝：%s", description).isNotNull();
    assertThat(thrown.getMessage()).containsAnyOf(row.expectedConstraint().split("\\|"));
  }

  /** TXN-D03 的行：底子是一笔支出（金额 10、汇率 1、分类和账户都在本账本），记录只违反的那一条约束（REFUND 行有两个候选，用 | 分隔）。 */
  record TransactionRow(
      String description,
      String type,
      BigDecimal amount,
      BigDecimal exchangeRate,
      BigDecimal baseAmount,
      BigDecimal principalAmount,
      boolean withCategory,
      boolean toOtherAccount,
      boolean deletedAtOnly,
      String expectedConstraint) {}

  static Stream<Arguments> rowsViolatingOneCheck() {
    BigDecimal ten = new BigDecimal("10");
    BigDecimal one = BigDecimal.ONE;
    return Stream.of(
        arguments(
            "金额是 0",
            new TransactionRow(
                "金额是 0",
                "EXPENSE",
                new BigDecimal("0"),
                one,
                new BigDecimal("0.00"),
                null,
                true,
                false,
                false,
                "ck_transactions_amount")),
        arguments(
            "金额是负数",
            new TransactionRow(
                "金额是负数",
                "EXPENSE",
                new BigDecimal("-5"),
                one,
                new BigDecimal("-5.00"),
                null,
                true,
                false,
                false,
                "ck_transactions_amount")),
        arguments(
            "汇率是 0",
            new TransactionRow(
                "汇率是 0",
                "EXPENSE",
                ten,
                new BigDecimal("0"),
                ten,
                null,
                true,
                false,
                false,
                "ck_transactions_exchange_rate")),
        arguments(
            "本金金额大于金额",
            new TransactionRow(
                "本金金额大于金额",
                "EXPENSE",
                ten,
                one,
                ten,
                new BigDecimal("20"),
                true,
                false,
                false,
                "ck_transactions_principal")),
        arguments(
            "转账带分类",
            new TransactionRow(
                "转账带分类",
                "TRANSFER",
                ten,
                one,
                ten,
                null,
                true,
                true,
                false,
                "ck_transactions_by_type")),
        arguments(
            "转账没有转入账户",
            new TransactionRow(
                "转账没有转入账户",
                "TRANSFER",
                ten,
                one,
                ten,
                null,
                false,
                false,
                false,
                "ck_transactions_by_type")),
        arguments(
            "支出带转入账户",
            new TransactionRow(
                "支出带转入账户",
                "EXPENSE",
                ten,
                one,
                ten,
                null,
                true,
                true,
                false,
                "ck_transactions_by_type")),
        arguments(
            "支出没有分类",
            new TransactionRow(
                "支出没有分类",
                "EXPENSE",
                ten,
                one,
                ten,
                null,
                false,
                false,
                false,
                "ck_transactions_by_type")),
        arguments(
            "deleted_at 有值而 deleted_by 为空",
            new TransactionRow(
                "deleted_at 有值而 deleted_by 为空",
                "EXPENSE",
                ten,
                one,
                ten,
                null,
                true,
                false,
                true,
                "ck_transactions_deleted")),
        arguments(
            "type 是 REFUND",
            new TransactionRow(
                "type 是 REFUND",
                "REFUND",
                ten,
                one,
                ten,
                null,
                true,
                false,
                false,
                "ck_transactions_type|ck_transactions_by_type")));
  }

  @Test
  @DisplayName("删掉被引用的行被外键拒绝：有交易的账户、被 created_by 引用的用户")
  void deletingReferencedRowsIsRefused() {
    // TXN-D04（数据库规范 3.2；GR-19：不级联删除）
    UUID ledgerId = newLedger();
    UUID accountId = UUID.randomUUID();
    UUID categoryId = UUID.randomUUID();
    insertAccount(accountId, ledgerId);
    insertCategory(categoryId, ledgerId);
    insertTransaction(
        ledgerId,
        "EXPENSE",
        new BigDecimal("10"),
        BigDecimal.ONE,
        new BigDecimal("10.00"),
        null,
        LocalDate.of(2026, 12, 20),
        categoryId,
        accountId,
        null,
        null,
        false);
    assertThatThrownBy(() ->
            jdbcTemplate.update("DELETE FROM accounts WHERE id = ?::uuid", accountId.toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_account_ledger");

    // 单独造一个用户只被 created_by 引用，删除它时断言才落在这一条外键上
    UUID recorder = newUserWithoutLedger();
    insertTransaction(
        ledgerId,
        "EXPENSE",
        new BigDecimal("10"),
        BigDecimal.ONE,
        new BigDecimal("10.00"),
        null,
        LocalDate.of(2026, 12, 20),
        categoryId,
        accountId,
        null,
        null,
        false);
    jdbcTemplate.update(
        "UPDATE transactions SET created_by = ?::uuid WHERE ledger_id = ?::uuid",
        recorder.toString(),
        ledgerId.toString());
    assertThatThrownBy(
            () -> jdbcTemplate.update("DELETE FROM users WHERE id = ?::uuid", recorder.toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_created_by");
  }

  @Test
  @DisplayName("交易经真实的仓储保存后读回：字段一致，四个查询的分支都对，账本之间互不可见")
  void repositoryRoundTripsTransactions() {
    // 仓储的读写链路在真实的表上走一遍：主键由应用赋值的 persist/merge、find 按账本且含已删除、
    // existsByAccount 含“只在转入账户上”的一笔且含已删除没清除的、findEarliestTransactionDate 不含已删除
    UUID ledgerId = newLedger();
    UUID otherLedger = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID accountInOtherLedger = UUID.randomUUID();
    UUID expenseCategory = UUID.randomUUID();
    UUID incomeCategory = UUID.randomUUID();
    UUID recorder = newUserWithoutLedger();
    insertAccount(accountA, ledgerId);
    insertAccount(accountB, ledgerId);
    insertAccount(accountInOtherLedger, otherLedger);
    insertCategory(expenseCategory, ledgerId);
    insertCategory(incomeCategory, ledgerId);

    // 分类的仓储按账本和标识取：本账本里取得到，别的账本取不到（账本的隔离）
    assertThat(categoryRepository.findByLedgerIdAndId(ledgerId, expenseCategory)).isPresent();
    assertThat(categoryRepository.findByLedgerIdAndId(otherLedger, expenseCategory)).isEmpty();

    // 一笔最早的收入（12-10）、一笔转账（12-15）、一笔支出（12-20，记账人是造出来的用户）
    Transaction income =
        Transaction.record(
            UUID.randomUUID(),
            ledgerId,
            TransactionType.INCOME,
            Money.of("100", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 10),
            accountA,
            incomeCategory,
            false,
            null,
            null,
            recorder,
            T0);
    Transaction transferTx =
        Transaction.transfer(
            UUID.randomUUID(),
            ledgerId,
            Money.of("50", "CNY"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            "CNY",
            Money.of("50", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 15),
            accountA,
            accountB,
            null,
            "搬家",
            recorder,
            T0);
    Transaction expense =
        Transaction.record(
            UUID.randomUUID(),
            ledgerId,
            TransactionType.EXPENSE,
            Money.of("12.50", "CNY"),
            BigDecimal.ONE,
            ExchangeRateSource.AUTO,
            null,
            null,
            2,
            LocalDate.of(2026, 12, 20),
            accountA,
            expenseCategory,
            false,
            null,
            "午饭",
            recorder,
            T0);
    assertThat(transactionRepository.save(income).isNew()).isFalse();
    assertThat(transactionRepository.save(transferTx).isNew()).isFalse();
    assertThat(transactionRepository.save(expense).isNew()).isFalse();

    // 按账本和标识读：字段一致（汇率 1 读回来是 1.0000000000，用比较数值的断言）；别的账本读不到（账本的隔离）
    Transaction loaded =
        transactionRepository.findByLedgerIdAndId(ledgerId, expense.getId()).orElseThrow();
    assertThat(loaded.getId()).isEqualTo(expense.getId());
    assertThat(loaded.getLedgerId()).isEqualTo(ledgerId);
    assertThat(loaded.getType()).isEqualTo(TransactionType.EXPENSE);
    assertThat(loaded.getAmount().compareTo(Money.of("12.50", "CNY"))).isZero();
    assertThat(loaded.getExchangeRate()).isEqualByComparingTo("1");
    assertThat(loaded.getBaseAmount()).isEqualByComparingTo("12.50");
    assertThat(loaded.getPrincipalAmount()).isEmpty();
    assertThat(loaded.getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    assertThat(loaded.getAccountId()).isEqualTo(accountA);
    assertThat(loaded.getCategoryId()).contains(expenseCategory);
    assertThat(loaded.getToAccountId()).isEmpty();
    assertThat(loaded.getNote()).contains("午饭");
    assertThat(loaded.getSource()).isEqualTo(TransactionSource.MANUAL);
    assertThat(loaded.getCreatedBy()).contains(recorder);
    assertThat(loaded.getCreatedAt()).isEqualTo(T0);
    assertThat(loaded.isDeleted()).isFalse();
    assertThat(transactionRepository.findByLedgerIdAndId(otherLedger, expense.getId())).isEmpty();

    // 更新走 merge：改金额、账户、日期、备注之后读回是新值
    expense.change(
        TransactionType.EXPENSE,
        Money.of("15", "CNY"),
        BigDecimal.ONE,
        ExchangeRateSource.AUTO,
        null,
        null,
        2,
        LocalDate.of(2026, 12, 21),
        accountB,
        null,
        null,
        null,
        null,
        null,
        expenseCategory,
        false,
        null,
        "晚饭",
        T1);
    transactionRepository.save(expense);
    Transaction reloaded =
        transactionRepository.findByLedgerIdAndId(ledgerId, expense.getId()).orElseThrow();
    assertThat(reloaded.getAmount().compareTo(Money.of("15", "CNY"))).isZero();
    assertThat(reloaded.getAccountId()).isEqualTo(accountB);
    assertThat(reloaded.getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 21));
    assertThat(reloaded.getNote()).contains("晚饭");
    assertThat(reloaded.getUpdatedAt()).isEqualTo(T1);

    // 有没有交易：转出账户、只在转入账户上的转账、别的账本里没有交易的账户
    assertThat(transactionRepository.existsByAccount(ledgerId, accountA)).isTrue();
    assertThat(transactionRepository.existsByAccount(ledgerId, accountB)).isTrue();
    assertThat(transactionRepository.existsByAccount(otherLedger, accountInOtherLedger)).isFalse();

    // 最早的一笔：转账之前是 12-10 的收入
    assertThat(transactionRepository.findEarliestTransactionDate(ledgerId, accountA))
        .contains(LocalDate.of(2026, 12, 10));

    // 逻辑删除之后：find 还能取到（含已删除的），existsByAccount 仍为真（含已删除但没清除的），最早的一笔不含它
    income.delete(T2, recorder);
    transactionRepository.save(income);
    Transaction deleted =
        transactionRepository.findByLedgerIdAndId(ledgerId, income.getId()).orElseThrow();
    assertThat(deleted.isDeleted()).isTrue();
    assertThat(deleted.getDeletedAt()).contains(T2);
    assertThat(deleted.getDeletedBy()).contains(recorder);
    assertThat(transactionRepository.existsByAccount(ledgerId, accountA)).isTrue();
    assertThat(transactionRepository.findEarliestTransactionDate(ledgerId, accountA))
        .contains(LocalDate.of(2026, 12, 15));

    // 没有交易时最早的一笔为空
    assertThat(transactionRepository.findEarliestTransactionDate(otherLedger, accountInOtherLedger))
        .isEmpty();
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
        "txn" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行账户：现金类型，币种人民币，期初 0、期初日期 2026-12-01，排序 1，创建人为空；名称加随机后缀，同一个账本里不重名。 */
  private void insertAccount(UUID id, UUID ledgerId) {
    jdbcTemplate.update(
        """
        INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
            opening_date, status, sort_order, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', 0, DATE '2026-12-01',
            'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        "工资卡" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行分类：一级的支出分类，正常状态，创建人为空；名称加随机后缀，同一个账本里不重名。 */
  private void insertCategory(UUID id, UUID ledgerId) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'EXPENSE', NULL, ?, NULL, false, false, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        "餐饮" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /**
   * 直接插一行交易：币种人民币、来源 MANUAL、创建人为空、created_at/updated_at 是当前时刻； 其余的列照参数传入，让每行只违反要测的那一条约束。 {@code
   * deletedAtOnly} 为真时只填 deleted_at（违反 ck_transactions_deleted）。 {@code memberProfileId}
   * 是成员档案的标识（FAM-D13 传不存在的标识）。
   */
  private void insertTransaction(
      UUID ledgerId,
      String type,
      BigDecimal amount,
      BigDecimal exchangeRate,
      BigDecimal baseAmount,
      BigDecimal principalAmount,
      LocalDate transactionDate,
      UUID categoryId,
      UUID accountId,
      UUID toAccountId,
      UUID memberProfileId,
      boolean deletedAtOnly) {
    // V0018 扩了 ck_transactions_by_type：转账行的五个两腿列必须全非空（迁移回填的口径——同币种、汇率 1），
    // 收入支出行必须全空；其余的列照参数传，让每行只违反要测的那一条约束
    boolean transfer = "TRANSFER".equals(type);
    jdbcTemplate.update(
        """
        INSERT INTO transactions (id, ledger_id, type, amount, currency_code, exchange_rate,
            base_amount, principal_amount, transaction_date, category_id, account_id,
            to_account_id, member_profile_id, note, source, created_by, deleted_at, deleted_by,
            created_at, updated_at, exchange_rate_source, settled_amount,
            to_currency_code, to_amount, to_exchange_rate, to_base_amount, conversion_rate,
            related_transaction_id)
        VALUES (?::uuid, ?::uuid, ?, ?, 'CNY', ?, ?, ?, ?, ?::uuid, ?::uuid, ?::uuid, ?::uuid, NULL,
            'MANUAL', NULL, ?, NULL, ?, ?, 'AUTO', NULL,
            ?, ?, ?, ?, ?, NULL)
        """,
        UUID.randomUUID().toString(),
        ledgerId.toString(),
        type,
        amount,
        exchangeRate,
        baseAmount,
        principalAmount,
        OffsetDateTime.of(transactionDate, java.time.LocalTime.MIDNIGHT, ZoneOffset.UTC),
        categoryId == null ? null : categoryId.toString(),
        accountId.toString(),
        toAccountId == null ? null : toAccountId.toString(),
        memberProfileId == null ? null : memberProfileId.toString(),
        deletedAtOnly ? OffsetDateTime.now(ZoneOffset.UTC) : null,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC),
        transfer ? "CNY" : null,
        transfer ? amount : null,
        transfer ? exchangeRate : null,
        transfer ? baseAmount : null,
        transfer ? exchangeRate : null);
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
