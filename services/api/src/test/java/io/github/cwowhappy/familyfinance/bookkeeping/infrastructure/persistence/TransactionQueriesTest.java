package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.RecordedRefs;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.AccountBalanceDomainService;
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

/**
 * 交易仓储的查询（设计 1.3 节末尾）：按账户汇总四类交易的合计、最近一笔记账的引用、流水列表的分页和排序。 用例是 ACT-D08、ACT-D09（test-cases/资金账户.md）和
 * TXN-D05、TXN-D06（test-cases/记账.md）， 另加流水列表按账户筛选（TXN-I06、TXN-I09 的口径）和分页总数的一两条。
 *
 * <p>造数用真实的聚合加仓储保存（时间照参数传入），账户、分类、账本、用户用 JDBC 直接插行（照 TransactionsMigrationTest 的写法）。
 * 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class TransactionQueriesTest extends AbstractIntegrationTest {

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private AccountRepository accountRepository;

  @Autowired private AccountBalanceDomainService balanceService;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 记账时间依次后移的底子：T0 到 T6 相差一小时，created_at 能分出先后。 */
  private static final Instant T0 = Instant.parse("2026-12-19T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-12-19T01:00:00Z");

  private static final Instant T2 = Instant.parse("2026-12-19T02:00:00Z");

  private static final Instant T3 = Instant.parse("2026-12-19T03:00:00Z");

  private static final Instant T4 = Instant.parse("2026-12-19T04:00:00Z");

  private static final Instant T5 = Instant.parse("2026-12-19T05:00:00Z");

  private static final Instant T6 = Instant.parse("2026-12-19T06:00:00Z");

  @Test
  @DisplayName("summarizeByAccount 只算要的账户、不含已删除的，余额照 BR-06 拼出来（ACT-D08、TXN-D05）")
  void summarizeByAccountFiltersAccountsAndDeletedRows() {
    // ACT-D08（设计 1.3；决策 02；BR-06）：A（期初 100）、B（期初 200）在 P；C 在 Q。
    // A：收入 50、支出 30、转出 20（到 B）、删除的支出 999；C：收入 5000
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID accountC = UUID.randomUUID();
    UUID incomeCategory = insertCategory(UUID.randomUUID(), ledgerP, "INCOME");
    UUID expenseCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    UUID incomeCategoryInQ = insertCategory(UUID.randomUUID(), ledgerQ, "INCOME");
    insertAccount(accountA, ledgerP, "100");
    insertAccount(accountB, ledgerP, "200");
    insertAccount(accountC, ledgerQ, "0");

    saveTransaction(
        ledgerP,
        TransactionType.INCOME,
        "50",
        LocalDate.of(2026, 12, 10),
        T0,
        accountA,
        null,
        incomeCategory,
        null);
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "30",
        LocalDate.of(2026, 12, 15),
        T1,
        accountA,
        null,
        expenseCategory,
        null);
    saveTransaction(
        ledgerP,
        TransactionType.TRANSFER,
        "20",
        LocalDate.of(2026, 12, 18),
        T2,
        accountA,
        accountB,
        null,
        null);
    Transaction deleted =
        saveTransaction(
            ledgerP,
            TransactionType.EXPENSE,
            "999",
            LocalDate.of(2026, 12, 20),
            T3,
            accountA,
            null,
            expenseCategory,
            null);
    deleted.delete(T6, newUserWithoutLedger());
    transactionRepository.save(deleted);
    saveTransaction(
        ledgerQ,
        TransactionType.INCOME,
        "5000",
        LocalDate.of(2026, 12, 20),
        T4,
        accountC,
        null,
        incomeCategoryInQ,
        null);

    // 汇总：A 转出 20 计转出项，B 转入 20 计转入项；已删除的 999 不计；C（有交易但没被问到）不在结果里
    Map<UUID, TransactionSums> sums =
        transactionRepository.summarizeByAccount(ledgerP, List.of(accountA, accountB));
    assertThat(sums).containsOnlyKeys(accountA, accountB);
    TransactionSums sumsA = sums.get(accountA);
    assertThat(sumsA.income()).isEqualByComparingTo("50");
    assertThat(sumsA.expense()).isEqualByComparingTo("30");
    assertThat(sumsA.transferOut()).isEqualByComparingTo("20");
    assertThat(sumsA.transferIn()).isEqualByComparingTo("0");
    TransactionSums sumsB = sums.get(accountB);
    assertThat(sumsB.income()).isEqualByComparingTo("0");
    assertThat(sumsB.expense()).isEqualByComparingTo("0");
    assertThat(sumsB.transferOut()).isEqualByComparingTo("0");
    assertThat(sumsB.transferIn()).isEqualByComparingTo("20");

    // 一笔转账只有一个账户在 accountIds 里时，那一项照样算进去
    Map<UUID, TransactionSums> onlyB =
        transactionRepository.summarizeByAccount(ledgerP, List.of(accountB));
    assertThat(onlyB.get(accountB).transferIn()).isEqualByComparingTo("20");

    // TXN-D05（ACT-D05 写的“调账户列表的查询”）：余额 = summarizeByAccount 加上领域服务
    // A：100 + 50 − 30 − 20 = 100；B：200 + 20 = 220；D（Q 里的账户）不在结果里
    Account loadedA = accountRepository.findById(ledgerP, accountA).orElseThrow();
    Account loadedB = accountRepository.findById(ledgerP, accountB).orElseThrow();
    assertThat(balanceService.cashBalance(loadedA, sumsA)).isEqualByComparingTo("100");
    assertThat(balanceService.cashBalance(loadedB, sumsB)).isEqualByComparingTo("220");
    assertThat(transactionRepository.summarizeByAccount(ledgerP, List.of())).isEmpty();
  }

  @Test
  @DisplayName("findLastRecorded 按记账时间取最近一笔：收支给账户和分类，转账给转出账户（ACT-D09）")
  void findLastRecordedReturnsLatestRecordedByType() {
    // ACT-D09（设计 1.3；决策 07）：zhang 在 P 里依次记了支出（A、餐饮）、支出（B、交通）、收入（A、工资）、转账（B → A）；
    // 另有别人的支出和 zhang 自己删除的支出（记账时间更晚）——最近的一笔支出仍然是（B、交通）
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID foodCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    UUID transportCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    UUID salaryCategory = insertCategory(UUID.randomUUID(), ledgerP, "INCOME");
    UUID expenseCategoryInQ = insertCategory(UUID.randomUUID(), ledgerQ, "EXPENSE");
    insertAccount(accountA, ledgerP, "0");
    insertAccount(accountB, ledgerP, "0");
    UUID zhang = newUserWithoutLedger();
    UUID other = newUserWithoutLedger();

    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "10",
        LocalDate.of(2026, 12, 20),
        T0,
        accountA,
        null,
        foodCategory,
        zhang);
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "5",
        LocalDate.of(2026, 12, 21),
        T1,
        accountB,
        null,
        transportCategory,
        zhang);
    saveTransaction(
        ledgerP,
        TransactionType.INCOME,
        "500",
        LocalDate.of(2026, 12, 22),
        T2,
        accountA,
        null,
        salaryCategory,
        zhang);
    saveTransaction(
        ledgerP,
        TransactionType.TRANSFER,
        "20",
        LocalDate.of(2026, 12, 23),
        T3,
        accountB,
        accountA,
        null,
        zhang);
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "77",
        LocalDate.of(2026, 12, 24),
        T4,
        accountA,
        null,
        foodCategory,
        other);
    Transaction deletedBySelf =
        saveTransaction(
            ledgerP,
            TransactionType.EXPENSE,
            "88",
            LocalDate.of(2026, 12, 25),
            T5,
            accountA,
            null,
            foodCategory,
            zhang);
    deletedBySelf.delete(T6, zhang);
    transactionRepository.save(deletedBySelf);

    RecordedRefs lastExpense =
        transactionRepository
            .findLastRecorded(ledgerP, zhang, TransactionType.EXPENSE)
            .orElseThrow();
    assertThat(lastExpense.accountId()).isEqualTo(accountB);
    assertThat(lastExpense.categoryId()).isEqualTo(transportCategory);

    RecordedRefs lastIncome =
        transactionRepository
            .findLastRecorded(ledgerP, zhang, TransactionType.INCOME)
            .orElseThrow();
    assertThat(lastIncome.accountId()).isEqualTo(accountA);
    assertThat(lastIncome.categoryId()).isEqualTo(salaryCategory);

    RecordedRefs lastTransfer =
        transactionRepository
            .findLastRecorded(ledgerP, zhang, TransactionType.TRANSFER)
            .orElseThrow();
    assertThat(lastTransfer.accountId()).isEqualTo(accountB);
    assertThat(lastTransfer.categoryId()).isNull();

    // Q 里没有 zhang 的交易
    assertThat(transactionRepository.findLastRecorded(ledgerQ, zhang, TransactionType.EXPENSE))
        .isEmpty();
  }

  @Test
  @DisplayName("流水列表：日期倒序、记账时间倒序，按账户筛选时转出转入都算，总数同条件（TXN-I06、TXN-I09 的口径）")
  void listFiltersByAccountCountingBothSidesOfTransfers() {
    // 底子照 TXN-I06：支出 12-20 12:00（A）、收入 12-25（A，已删除）、转账 12-20 18:00（A → B）、支出 12-26（B）
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID foodCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    UUID transportCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    UUID salaryCategory = insertCategory(UUID.randomUUID(), ledgerP, "INCOME");
    insertAccount(accountA, ledgerP, "0");
    insertAccount(accountB, ledgerP, "0");

    Transaction expenseAtNoon =
        saveTransaction(
            ledgerP,
            TransactionType.EXPENSE,
            "12.50",
            LocalDate.of(2026, 12, 20),
            T0,
            accountA,
            null,
            foodCategory,
            null);
    Transaction deletedIncome =
        saveTransaction(
            ledgerP,
            TransactionType.INCOME,
            "500",
            LocalDate.of(2026, 12, 25),
            T1,
            accountA,
            null,
            salaryCategory,
            null);
    deletedIncome.delete(T6, newUserWithoutLedger());
    transactionRepository.save(deletedIncome);
    Transaction transferOut =
        saveTransaction(
            ledgerP,
            TransactionType.TRANSFER,
            "100",
            LocalDate.of(2026, 12, 20),
            T2,
            accountA,
            accountB,
            null,
            null);
    Transaction expenseLatest =
        saveTransaction(
            ledgerP,
            TransactionType.EXPENSE,
            "8",
            LocalDate.of(2026, 12, 26),
            T3,
            accountB,
            null,
            transportCategory,
            null);

    // 全部：12-26 的支出、12-20 18:00 的转账、12-20 12:00 的支出（日期倒序、记账时间倒序）；已删除的收入不在
    TransactionSearchPage all = transactionRepository.search(ledgerP, noFilter(), 0, 50);
    assertThat(all.total()).isEqualTo(3);
    assertThat(all.items())
        .extracting(Transaction::getId)
        .containsExactly(expenseLatest.getId(), transferOut.getId(), expenseAtNoon.getId());

    // 按 A 筛选：A 是转出方，转账也算（TXN-I09）
    TransactionSearchPage byA =
        transactionRepository.search(ledgerP, filterByAccount(accountA), 0, 50);
    assertThat(byA.total()).isEqualTo(2);
    assertThat(byA.items())
        .extracting(Transaction::getId)
        .containsExactly(transferOut.getId(), expenseAtNoon.getId());

    // 按 B 筛选：B 是转入方，转账也在（TXN-I09）
    TransactionSearchPage byB =
        transactionRepository.search(ledgerP, filterByAccount(accountB), 0, 50);
    assertThat(byB.total()).isEqualTo(2);
    assertThat(byB.items())
        .extracting(Transaction::getId)
        .containsExactly(expenseLatest.getId(), transferOut.getId());
  }

  @Test
  @DisplayName("日期和记账时间都相同时按标识兜底，顺序稳定（TXN-D06）")
  void listBreaksTiesByIdDescending() {
    // TXN-D06（FS-TXN-05 处理逻辑第 3 步；接口设计 3.6）：三笔交易日期相同、记账时间相同，标识 t1 < t2 < t3
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID foodCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    insertAccount(accountA, ledgerP, "0");
    UUID t1 = orderedUuid(1);
    UUID t2 = orderedUuid(2);
    UUID t3 = orderedUuid(3);
    saveTransactionWithId(
        t1,
        ledgerP,
        TransactionType.EXPENSE,
        "1",
        LocalDate.of(2026, 12, 20),
        T0,
        accountA,
        foodCategory);
    saveTransactionWithId(
        t2,
        ledgerP,
        TransactionType.EXPENSE,
        "2",
        LocalDate.of(2026, 12, 20),
        T0,
        accountA,
        foodCategory);
    saveTransactionWithId(
        t3,
        ledgerP,
        TransactionType.EXPENSE,
        "3",
        LocalDate.of(2026, 12, 20),
        T0,
        accountA,
        foodCategory);

    TransactionSearchPage page = transactionRepository.search(ledgerP, noFilter(), 0, 50);
    assertThat(page.total()).isEqualTo(3);
    assertThat(page.items()).extracting(Transaction::getId).containsExactly(t3, t2, t1);
  }

  @Test
  @DisplayName("分页：总数按同样的条件算，翻页取余下的，筛不到的账户是空页零总数")
  void listPaginatesAndCountsSameConditions() {
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID foodCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    insertAccount(accountA, ledgerP, "0");
    insertAccount(accountB, ledgerP, "0");
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "1",
        LocalDate.of(2026, 12, 20),
        T0,
        accountA,
        null,
        foodCategory,
        null);
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "2",
        LocalDate.of(2026, 12, 21),
        T1,
        accountA,
        null,
        foodCategory,
        null);
    saveTransaction(
        ledgerP,
        TransactionType.EXPENSE,
        "3",
        LocalDate.of(2026, 12, 22),
        T2,
        accountA,
        null,
        foodCategory,
        null);

    TransactionSearchPage firstPage = transactionRepository.search(ledgerP, noFilter(), 0, 2);
    assertThat(firstPage.total()).isEqualTo(3);
    assertThat(firstPage.items()).hasSize(2);
    assertThat(firstPage.items().get(0).getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 22));
    TransactionSearchPage secondPage = transactionRepository.search(ledgerP, noFilter(), 1, 2);
    assertThat(secondPage.total()).isEqualTo(3);
    assertThat(secondPage.items()).hasSize(1);
    assertThat(secondPage.items().get(0).getTransactionDate())
        .isEqualTo(LocalDate.of(2026, 12, 20));
    // 翻过最后一页：空页，总数不变
    assertThat(transactionRepository.search(ledgerP, noFilter(), 2, 2).items()).isEmpty();
    // 按没有交易的账户筛选：空页零总数
    TransactionSearchPage none =
        transactionRepository.search(ledgerP, filterByAccount(accountB), 0, 50);
    assertThat(none.total()).isZero();
    assertThat(none.items()).isEmpty();
  }

  @Test
  @DisplayName("损益行不进余额、外币消费按实扣进余额（BAL-D01）")
  void fxRowIsExcludedFromBalanceAndForeignExpenseCountsSettledAmount() {
    // BAL-D01（需求 23、34、45；BR-06；设计 1.4.4 节）：账户 C 期初 500、一笔转入 13.89、一条指向它的损益行
    // （收入 0.01、source FX_GAIN_LOSS、挂 C）——损益的 0.01 被排除（sumByAccountSide 的 source <> FX_GAIN_LOSS；
    // sumByToAccount 本来就进不来损益行，它的 to_account_id 是空）；账户 A：一笔外币消费实扣 721.00（amount 100 USD）
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID accountC = UUID.randomUUID();
    UUID expenseCategory = insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE");
    insertAccount(accountA, ledgerP, "0");
    insertAccount(accountB, ledgerP, "0");
    insertAccount(accountC, ledgerP, "500");

    Transaction transfer =
        saveTransaction(
            ledgerP,
            TransactionType.TRANSFER,
            "13.89",
            LocalDate.of(2026, 12, 18),
            T2,
            accountB,
            accountC,
            null,
            null);
    Transaction fxRow =
        Transaction.recordExchangeGainLoss(
            UUID.randomUUID(),
            ledgerP,
            TransactionType.INCOME,
            Money.of("0.01", "CNY"),
            LocalDate.of(2026, 12, 18),
            2,
            expenseCategory,
            accountC,
            transfer.getId(),
            null,
            T3);
    transactionRepository.save(fxRow);
    // 账户 A 的外币消费：amount 100（美元，交易币种）、settled 721.00（人民币，账户币种就是本位币）
    Transaction foreignExpense =
        Transaction.record(
            UUID.randomUUID(),
            ledgerP,
            TransactionType.EXPENSE,
            Money.of("100", "USD"),
            new BigDecimal("7.20"),
            ExchangeRateSource.AUTO,
            Money.of("721.00", "CNY"),
            BigDecimal.ONE,
            2,
            LocalDate.of(2026, 12, 20),
            accountA,
            expenseCategory,
            false,
            null,
            null,
            null,
            T4);
    transactionRepository.save(foreignExpense);

    Map<UUID, TransactionSums> sums =
        transactionRepository.summarizeByAccount(ledgerP, List.of(accountA, accountC));
    TransactionSums sumsC = sums.get(accountC);
    assertThat(sumsC.income()).as("损益行的 0.01 被排除").isEqualByComparingTo("0");
    assertThat(sumsC.expense()).isEqualByComparingTo("0");
    assertThat(sumsC.transferOut()).isEqualByComparingTo("0");
    assertThat(sumsC.transferIn()).as("转入的 13.89 计转入项").isEqualByComparingTo("13.89");
    TransactionSums sumsA = sums.get(accountA);
    assertThat(sumsA.expense())
        .as("外币消费按实扣进余额（coalesce(settled_amount, amount)），不是 100.00")
        .isEqualByComparingTo("721.00");

    // 余额（照 BR-06 拼）：C = 500 + 13.89 = 513.89（损益不重复计入）
    Account loadedC = accountRepository.findById(ledgerP, accountC).orElseThrow();
    assertThat(balanceService.cashBalance(loadedC, sumsC)).isEqualByComparingTo("513.89");
  }

  /** 不筛任何条件的查找条件（F-003 的 search 用）。 */
  private static TransactionFilter noFilter() {
    return TransactionFilter.of(null, null, null, null, null, null, null, null, null, null);
  }

  /** 只按一个账户筛选的查找条件（F-003 的 search 用）。 */
  private static TransactionFilter filterByAccount(UUID accountId) {
    return TransactionFilter.of(
        List.of(accountId), List.of(), List.of(), null, null, null, null, null, null, null);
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
        "txnq" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行账户：现金类型，币种人民币，期初余额照参数、期初日期 2026-12-01，排序 1，创建人为空；名称加随机后缀，同一个账本里不重名。 */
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
        "工资卡" + randomSuffix(),
        openingBalance,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行分类：一级分类，类型照参数（收入或支出），正常状态，创建人为空；名称加随机后缀，同一个账本里不重名。 */
  private UUID insertCategory(UUID id, UUID ledgerId, String type) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, NULL, ?, NULL, false, false, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        "分类" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return id;
  }

  /** 记一笔并保存：金额人民币、汇率 1、备注空，日期和记账时间照参数（要分先后时用时间控制），标识由应用生成。 */
  private Transaction saveTransaction(
      UUID ledgerId,
      TransactionType type,
      String amount,
      LocalDate date,
      Instant recordedAt,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId,
      UUID createdBy) {
    return saveTransactionWithId(
        UUID.randomUUID(),
        ledgerId,
        type,
        amount,
        date,
        recordedAt,
        accountId,
        toAccountId,
        categoryId,
        createdBy);
  }

  /** 同上，但标识照参数传：TXN-D06 用能排出大小的标识验证按标识兜底。 */
  private Transaction saveTransactionWithId(
      UUID id,
      UUID ledgerId,
      TransactionType type,
      String amount,
      LocalDate date,
      Instant recordedAt,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId,
      UUID createdBy) {
    Transaction transaction =
        type == TransactionType.TRANSFER
            ? Transaction.transfer(
                id,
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
                null,
                createdBy,
                recordedAt)
            : Transaction.record(
                id,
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
                false,
                null,
                null,
                createdBy,
                recordedAt);
    return transactionRepository.save(transaction);
  }

  /** 七参的重载少一个转入账户：收入支出用。 */
  private Transaction saveTransactionWithId(
      UUID id,
      UUID ledgerId,
      TransactionType type,
      String amount,
      LocalDate date,
      Instant recordedAt,
      UUID accountId,
      UUID categoryId) {
    return saveTransactionWithId(
        id, ledgerId, type, amount, date, recordedAt, accountId, null, categoryId, null);
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  /** TXN-D06 用的按字节递增的标识：0000…0001 < 0000…0002 < 0000…0003。 */
  private static UUID orderedUuid(int n) {
    return UUID.fromString("00000000-0000-0000-0000-00000000000" + n);
  }
}
