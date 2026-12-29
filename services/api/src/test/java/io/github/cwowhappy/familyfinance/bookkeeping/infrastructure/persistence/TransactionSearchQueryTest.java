package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 流水查找的数据层（test-cases/流水查找.md 第 3 节，SRCH-D01、D02）：一页、总数、两个合计三条查询共用同一组条件（决策 01）， 合计按本位币金额 {@code
 * base_amount} 算（决策 02）。数据用 JDBC 直接插行（账户、分类）和仓储保存（交易）， 对照的数用 JDBC 按同样的条件直接查库算出来。
 */
@IntegrationTest
class TransactionSearchQueryTest extends AbstractIntegrationTest {

  private static final Instant T0 = Instant.parse("2026-12-19T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-12-19T01:00:00Z");

  private static final Instant T2 = Instant.parse("2026-12-19T02:00:00Z");

  private static final Instant T3 = Instant.parse("2026-12-19T03:00:00Z");

  private static final Instant T4 = Instant.parse("2026-12-19T04:00:00Z");

  private static final Instant T5 = Instant.parse("2026-12-19T05:00:00Z");

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private TransactionTemplate transactions;

  @Test
  @DisplayName("五组筛选的一页、总数、两个合计都和直接查库按同样条件算的一致——三条查询共用同一组条件（SRCH-D01）")
  void searchMatchesDirectDatabaseQueriesForFiveFilterGroups() {
    Seed seed = newLedger();
    UUID ledger = seed.ledgerId();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID dining = insertCategory(UUID.randomUUID(), ledger, "EXPENSE");
    UUID transport = insertCategory(UUID.randomUUID(), ledger, "EXPENSE");
    UUID salary = insertCategory(UUID.randomUUID(), ledger, "INCOME");
    UUID loan = insertCategory(UUID.randomUUID(), ledger, "INCOME", true);
    insertAccount(accountA, ledger, "0");
    insertAccount(accountB, ledger, "0");

    saveTransaction(
        ledger,
        TransactionType.INCOME,
        "500.00",
        LocalDate.of(2026, 12, 27),
        T0,
        accountA,
        null,
        salary,
        false,
        "工资",
        seed.userId());
    saveTransaction(
        ledger,
        TransactionType.INCOME,
        "12.50",
        LocalDate.of(2026, 12, 26),
        T1,
        accountB,
        null,
        loan,
        true,
        "利息",
        seed.userId());
    saveTransaction(
        ledger,
        TransactionType.EXPENSE,
        "12.50",
        LocalDate.of(2026, 12, 26),
        T2,
        accountA,
        null,
        dining,
        false,
        "午饭 KFC",
        seed.userId());
    saveTransaction(
        ledger,
        TransactionType.EXPENSE,
        "300.00",
        LocalDate.of(2026, 11, 15),
        T3,
        accountB,
        null,
        dining,
        false,
        "早饭",
        seed.userId());
    saveTransaction(
        ledger,
        TransactionType.TRANSFER,
        "60.00",
        LocalDate.of(2026, 12, 27),
        T4,
        accountA,
        accountB,
        null,
        false,
        null,
        seed.userId());
    Transaction deleted =
        saveTransaction(
            ledger,
            TransactionType.EXPENSE,
            "99.00",
            LocalDate.of(2026, 12, 27),
            T5,
            accountA,
            null,
            transport,
            false,
            "打车",
            seed.userId());
    deleted.delete(T5, seed.userId());
    transactionRepository.save(deleted);

    // 五组筛选：账户、分类、类型加关键词、日期、金额
    TransactionFilter byAccount = filterByAccounts(accountA);
    TransactionFilter byCategory =
        TransactionFilter.of(null, List.of(dining), null, null, null, null, null, null, null, null);
    TransactionFilter byTypeAndKeyword =
        TransactionFilter.of(
            null, null, List.of(TransactionType.EXPENSE), "早饭", null, null, null, null, null, null);
    TransactionFilter byDate =
        TransactionFilter.of(
            null,
            null,
            null,
            null,
            LocalDate.of(2026, 12, 26),
            LocalDate.of(2026, 12, 26),
            null,
            null,
            null,
            null);
    TransactionFilter byAmount =
        TransactionFilter.of(
            null,
            null,
            null,
            null,
            null,
            null,
            new BigDecimal("60"),
            new BigDecimal("300"),
            null,
            null);
    List<TransactionFilter> groups =
        List.of(byAccount, byCategory, byTypeAndKeyword, byDate, byAmount);

    // 直接查库用的 SQL 片段和参数，和上面五组一一对应（同样的条件手工写一遍）
    List<String> extraConditions =
        List.of(
            " and (t.account_id = ?::uuid or t.to_account_id = ?::uuid)",
            " and t.category_id in (?::uuid)",
            " and t.type in ('EXPENSE') and lower(t.note) like ? escape '\\'",
            " and t.transaction_date between ? and ?",
            " and t.amount between ? and ?");
    List<List<Object>> extraArgs =
        List.of(
            List.of(accountA.toString(), accountA.toString()),
            List.of(dining.toString()),
            List.of(byTypeAndKeyword.keyword()),
            List.of(
                java.sql.Date.valueOf(LocalDate.of(2026, 12, 26)),
                java.sql.Date.valueOf(LocalDate.of(2026, 12, 26))),
            List.of(new BigDecimal("60"), new BigDecimal("300")));

    for (int group = 0; group < groups.size(); group++) {
      TransactionSearchPage page = transactionRepository.search(ledger, groups.get(group), 0, 50);
      Row direct = queryDirectTotals(ledger, extraConditions.get(group), extraArgs.get(group));
      assertThat(page.items()).as("第 %d 组筛选：一页的条数", group + 1).hasSize((int) direct.count());
      assertThat(page.total()).as("第 %d 组筛选：总数", group + 1).isEqualTo(direct.count());
      assertThat(page.incomeTotal())
          .as("第 %d 组筛选：收入合计", group + 1)
          .isEqualByComparingTo(direct.income())
          .hasScaleOf(2);
      assertThat(page.expenseTotal())
          .as("第 %d 组筛选：支出合计", group + 1)
          .isEqualByComparingTo(direct.expense())
          .hasScaleOf(2);
    }

    // 抽查按账户的那组的具体行：转出转入都算、已删除的 t6 不在结果里也不进合计（TXN-I09、GR-18 的口径）；
    // A 的三笔是转账（备注空）、工资、午饭 KFC——利息记在 B 上，不在 A 的结果里
    TransactionSearchPage searched = transactionRepository.search(ledger, byAccount, 0, 50);
    assertThat(searched.total()).isEqualTo(3);
    assertThat(searched.items())
        .extracting(transaction -> transaction.getNote().orElse(null))
        .containsExactly(null, "工资", "午饭 KFC");
    assertThat(searched.incomeTotal()).isEqualByComparingTo("500.00");
    assertThat(searched.expenseTotal()).isEqualByComparingTo("12.50");
  }

  @Test
  @DisplayName("合计算的是本位币金额：直接插一行 amount 10.20、base_amount 10.01，收入合计取 10.01（SRCH-D02）")
  void totalsUseBaseAmountColumn() {
    Seed seed = newLedger();
    UUID ledger = seed.ledgerId();
    UUID account = UUID.randomUUID();
    UUID salary = insertCategory(UUID.randomUUID(), ledger, "INCOME");
    insertAccount(account, ledger, "0");
    // 直接插一行：amount 和 base_amount 故意不等（两位小数下就不相等，不靠实现里舍入的细节分辨），合计只许认 base_amount
    transactions.execute(status -> {
      jdbcTemplate.update(
          """
          INSERT INTO transactions (id, ledger_id, type, amount, currency_code, exchange_rate,
              base_amount, principal_amount, transaction_date, category_id, account_id,
              note, source, created_by, created_at, updated_at)
          VALUES (?::uuid, ?::uuid, 'INCOME', 10.20, 'CNY', 1,
              10.01, NULL, DATE '2026-12-20', ?::uuid, ?::uuid,
              NULL, 'MANUAL', NULL, ?, ?)
          """,
          UUID.randomUUID().toString(),
          ledger.toString(),
          salary.toString(),
          account.toString(),
          OffsetDateTime.now(ZoneOffset.UTC),
          OffsetDateTime.now(ZoneOffset.UTC));
      return null;
    });

    TransactionSearchPage page =
        transactionRepository.search(
            ledger,
            TransactionFilter.of(
                null,
                null,
                List.of(TransactionType.INCOME),
                null,
                null,
                null,
                null,
                null,
                null,
                null),
            0,
            50);

    assertThat(page.total()).isEqualTo(1);
    // 10.20 和 10.01 不相等：合计取的是 base_amount 这列；两位小数照接口的约定
    assertThat(page.incomeTotal()).isEqualByComparingTo("10.01").hasScaleOf(2);
    assertThat(page.expenseTotal()).isEqualByComparingTo("0.00").hasScaleOf(2);
  }

  @Test
  @DisplayName("收支合计含损益行的 0.01、转账本体不计入，合计仍按 base_amount 求和（BAL-D02）")
  void totalsIncludeFxRowAndExcludeTransfers() {
    // BAL-D02（需求 44；设计 1.4.4 节）：损益行是收支流水、计入收支合计（“收入 − 支出 = 现金净增加”恒等式的补口）；
    // 转账不计入（现有口径）；合计按 base_amount 求和（本位币口径不变）
    Seed seed = newLedger();
    UUID ledger = seed.ledgerId();
    UUID accountB = UUID.randomUUID();
    UUID accountC = UUID.randomUUID();
    UUID gain = insertCategory(UUID.randomUUID(), ledger, "INCOME");
    UUID dining = insertCategory(UUID.randomUUID(), ledger, "EXPENSE");
    insertAccount(accountB, ledger, "0");
    insertAccount(accountC, ledger, "0");
    // 一笔转入 C 的转账（20.00）+ 一条指向它的损益行（收入 0.01、挂 C）+ 一笔普通支出（30.00）
    Transaction transfer =
        saveTransaction(
            ledger,
            TransactionType.TRANSFER,
            "20.00",
            LocalDate.of(2026, 12, 26),
            T0,
            accountB,
            accountC,
            null,
            false,
            null,
            seed.userId());
    Transaction fxRow =
        Transaction.recordExchangeGainLoss(
            UUID.randomUUID(),
            ledger,
            TransactionType.INCOME,
            Money.of("0.01", "CNY"),
            LocalDate.of(2026, 12, 26),
            2,
            gain,
            accountC,
            transfer.getId(),
            null,
            T1);
    transactionRepository.save(fxRow);
    saveTransaction(
        ledger,
        TransactionType.EXPENSE,
        "30.00",
        LocalDate.of(2026, 12, 26),
        T2,
        accountC,
        null,
        dining,
        false,
        null,
        seed.userId());

    TransactionSearchPage page =
        transactionRepository.search(
            ledger,
            TransactionFilter.of(null, null, null, null, null, null, null, null, null, null),
            0,
            50);

    assertThat(page.total()).as("三行都在一页里（损益行是真实的流水）").isEqualTo(3);
    assertThat(page.incomeTotal())
        .as("收入合计含损益行的 0.01，转账不计入")
        .isEqualByComparingTo("0.01")
        .hasScaleOf(2);
    assertThat(page.expenseTotal()).isEqualByComparingTo("30.00").hasScaleOf(2);
  }

  // ---------------------------------------------------------------- 直接查库和造数的辅助

  /** 直接查库按同样的条件数行、求两个合计（对照 search 的三条查询）。 */
  private Row queryDirectTotals(UUID ledgerId, String extraCondition, List<Object> extraArgs) {
    Object[] args = new Object[extraArgs.size() + 1];
    args[0] = ledgerId.toString();
    for (int i = 0; i < extraArgs.size(); i++) {
      args[i + 1] = extraArgs.get(i);
    }
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            """
            select count(*) as row_count,
                   coalesce(sum(case when t.type = 'INCOME' then t.base_amount else 0 end), 0) as income,
                   coalesce(sum(case when t.type = 'EXPENSE' then t.base_amount else 0 end), 0) as expense
            from transactions t
            where t.ledger_id = ?::uuid and t.deleted_at is null\
            """
                + extraCondition,
            args);
    return new Row(
        ((Number) row.get("row_count")).longValue(),
        new BigDecimal(row.get("income").toString()),
        new BigDecimal(row.get("expense").toString()));
  }

  /** 直接查库的一行：行数和两个合计。 */
  private record Row(long count, BigDecimal income, BigDecimal expense) {}

  /** 造数的产物：用户和账本的标识。 */
  private record Seed(UUID userId, UUID ledgerId) {}

  /** 造一个用户和一本个人账本（归属用户就是这个新用户）。 */
  private Seed newLedger() {
    UUID userId = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "srchq" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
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
    return new Seed(userId, ledgerId);
  }

  /** 直接插一行账户：现金类型，币种人民币，期初余额照参数、期初日期 2026-12-01，排序 1，创建人为空。 */
  private void insertAccount(UUID id, UUID ledgerId, String openingBalance) {
    jdbcTemplate.update(
        """
        INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
            opening_date, status, sort_order, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', ?::numeric, DATE '2026-12-01',
            'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        "工资卡" + UUID.randomUUID().toString().substring(0, 8),
        openingBalance,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行一级分类：类型照参数（收入或支出），正常状态、非本金往来，创建人为空。 */
  private UUID insertCategory(UUID id, UUID ledgerId, String type) {
    return insertCategory(id, ledgerId, type, false);
  }

  /** 同上，本金往来的标记照参数（收回借款这样的分类带标记）。 */
  private UUID insertCategory(UUID id, UUID ledgerId, String type, boolean principalFlow) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, NULL, ?, NULL, false, ?, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        "分类" + UUID.randomUUID().toString().substring(0, 8),
        principalFlow,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return id;
  }

  /** 记一笔并保存（过聚合）：金额人民币、汇率 1，日期和记账时间照参数，本金往来的标记照参数（带标记时本金金额等于金额）， 备注照参数（可空）。 */
  private Transaction saveTransaction(
      UUID ledgerId,
      TransactionType type,
      String amount,
      LocalDate date,
      Instant recordedAt,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId,
      boolean principalFlow,
      String note,
      UUID createdBy) {
    Transaction transaction =
        type == TransactionType.TRANSFER
            ? Transaction.transfer(
                UUID.randomUUID(),
                ledgerId,
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                "CNY",
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                2,
                date,
                accountId,
                toAccountId,
                null,
                note,
                createdBy,
                recordedAt)
            : Transaction.record(
                UUID.randomUUID(),
                ledgerId,
                type,
                Money.of(amount, "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                null,
                null,
                2,
                date,
                accountId,
                categoryId,
                principalFlow,
                null,
                note,
                createdBy,
                recordedAt);
    return transactionRepository.save(transaction);
  }

  /** 只按账户筛选的查找条件。 */
  private static TransactionFilter filterByAccounts(UUID... accountIds) {
    return TransactionFilter.of(
        List.of(accountIds), List.of(), List.of(), null, null, null, null, null, null, null);
  }
}
