package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 交易仓储的批量更新（设计 1.4 节；F-003 决策 05）：合并时的改归、改了本金往来标记（和合并之后）的重算与置空、 删除分类前“有没有交易”的核对。 用例是
 * CAT-D05、CAT-D06、CAT-D07（test-cases/分类与标签.md）。
 *
 * <p>批量更新绕过持久化上下文，核对结果直接对着数据库查（JDBC），不从仓储读聚合。 造数照 {@code TransactionQueriesTest}：交易用真实的聚合加仓储保存，
 * 账本、账户、分类用 JDBC 直接插行。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class TransactionsBulkUpdateTest extends AbstractIntegrationTest {

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 记账时间的底子；要分先后时用时间控制，这里不需要。 */
  private static final Instant T0 = Instant.parse("2026-12-19T00:00:00Z");

  private static final Instant T6 = Instant.parse("2026-12-19T06:00:00Z");

  @Test
  @DisplayName("recategorize 把名下交易全部改归目标分类，已删除未清除的一并改归，别的分类不动（CAT-D05）")
  void recategorizeMovesAllTransactionsIncludingDeletedOnes() {
    // CAT-D05（设计 1.4 节；验收 15）：咖啡 名下 3 笔（1 笔已删除未清除），交通 名下 1 笔；改归 餐饮 后
    // 咖啡的 3 笔（含已删除的）category_id 都是 餐饮，交通 那一笔不变；返回 3
    UUID ledgerP = newLedger();
    UUID accountA = insertAccount(ledgerP);
    UUID coffee = insertCategory(ledgerP, "咖啡");
    UUID transport = insertCategory(ledgerP, "交通");
    UUID dining = insertCategory(ledgerP, "餐饮");
    UUID first = saveExpense(ledgerP, "12.50", LocalDate.of(2026, 12, 10), accountA, coffee);
    UUID second = saveExpense(ledgerP, "8.00", LocalDate.of(2026, 12, 11), accountA, coffee);
    UUID deleted = saveExpense(ledgerP, "999.00", LocalDate.of(2026, 12, 12), accountA, coffee);
    deleteWithoutPurging(ledgerP, deleted);
    UUID untouched = saveExpense(ledgerP, "3.00", LocalDate.of(2026, 12, 13), accountA, transport);

    int moved = transactionRepository.recategorize(ledgerP, coffee, dining);

    assertThat(moved).isEqualTo(3);
    assertThat(categoryIdOf(first)).as("名下的交易改归目标分类").isEqualTo(dining);
    assertThat(categoryIdOf(second)).isEqualTo(dining);
    assertThat(categoryIdOf(deleted)).as("已删除未清除的一并改归").isEqualTo(dining);
    assertThat(categoryIdOf(untouched)).as("别的分类不动").isEqualTo(transport);
  }

  @Test
  @DisplayName("applyPrincipalAmount 重算本金金额等于金额、clearPrincipalAmount 再置空，已删除未清除的一并处理，转账不变（CAT-D06）")
  void principalAmountIsAppliedAndClearedForCategoryIncludingDeletedOnes() {
    // CAT-D06（设计 1.4 节；验收 23）：咖啡 名下 3 笔（1 笔已删除未清除），本金金额都是空；另有一笔转账。
    // 第一次 apply 返回 3 且这 3 笔 principal_amount 等于 amount；第二次 clear 返回 3 且都置空；转账不变
    UUID ledgerP = newLedger();
    UUID from = insertAccount(ledgerP);
    UUID to = insertAccount(ledgerP);
    UUID coffee = insertCategory(ledgerP, "咖啡");
    UUID first = saveExpense(ledgerP, "12.50", LocalDate.of(2026, 12, 10), from, coffee);
    UUID second = saveExpense(ledgerP, "8.00", LocalDate.of(2026, 12, 11), from, coffee);
    UUID deleted = saveExpense(ledgerP, "999.00", LocalDate.of(2026, 12, 12), from, coffee);
    deleteWithoutPurging(ledgerP, deleted);
    UUID transfer = saveTransfer(ledgerP, "20.00", LocalDate.of(2026, 12, 13), from, to);

    // 用例表的前置条件“本金金额都是空”：造数时分类不带本金往来标记，对着库核实一遍再动手
    assertThat(principalAmountOf(first)).as("前置：apply 之前本金金额是空").isNull();
    assertThat(principalAmountOf(second)).as("前置：apply 之前本金金额是空").isNull();
    assertThat(principalAmountOf(deleted)).as("前置：apply 之前本金金额是空").isNull();
    assertThat(principalAmountOf(transfer)).as("前置：转账没有本金金额").isNull();

    int applied = transactionRepository.applyPrincipalAmount(ledgerP, coffee);
    assertThat(applied).isEqualTo(3);
    assertThat(principalAmountOf(first)).as("本金金额重算成等于金额").isEqualByComparingTo("12.50");
    assertThat(principalAmountOf(second)).isEqualByComparingTo("8.00");
    assertThat(principalAmountOf(deleted)).as("已删除未清除的一并重算").isEqualByComparingTo("999.00");
    assertThat(principalAmountOf(transfer)).as("转账没有本金金额，不变").isNull();

    int cleared = transactionRepository.clearPrincipalAmount(ledgerP, coffee);
    assertThat(cleared).isEqualTo(3);
    assertThat(principalAmountOf(first)).as("再置空").isNull();
    assertThat(principalAmountOf(second)).isNull();
    assertThat(principalAmountOf(deleted)).isNull();
    assertThat(principalAmountOf(transfer)).isNull();
  }

  @Test
  @DisplayName("existsByCategory 只有已删除未清除的交易也是真，没有交易是假（CAT-D07）")
  void existsByCategoryCountsDeletedButNotPurged() {
    // CAT-D07（设计 1.4 节；验收 20）：咖啡 名下只有 1 笔已删除未清除的交易，existsByCategory 是真；
    // 另一个名下没有交易的分类是假（同一规则的另一半）
    UUID ledgerP = newLedger();
    UUID accountA = insertAccount(ledgerP);
    UUID coffee = insertCategory(ledgerP, "咖啡");
    UUID empty = insertCategory(ledgerP, "宠物");
    UUID onlyOne = saveExpense(ledgerP, "12.50", LocalDate.of(2026, 12, 10), accountA, coffee);
    deleteWithoutPurging(ledgerP, onlyOne);

    assertThat(transactionRepository.existsByCategory(ledgerP, coffee))
        .as("已删除但还没清除的也算名下有交易")
        .isTrue();
    assertThat(transactionRepository.existsByCategory(ledgerP, empty)).isFalse();
  }

  // ---------------------------------------------------------------- 造数和核对的辅助

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = newUser();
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

  /** 直接造一个用户（没有账本），返回标识：删除人要真实存在（deleted_by 有外键）。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "txnbulk" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行现金账户，返回标识：币种人民币，期初 0，期初日期 2026-12-01，排序 1，创建人为空。 */
  private UUID insertAccount(UUID ledgerId) {
    UUID accountId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
            opening_date, status, sort_order, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', 0, DATE '2026-12-01',
            'ACTIVE', 1, NULL, ?, ?)
        """,
        accountId.toString(),
        ledgerId.toString(),
        "工资卡" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return accountId;
  }

  /** 直接插一行一级支出分类，返回标识：名称加随机后缀，同一个账本里不重名。 */
  private UUID insertCategory(UUID ledgerId, String name) {
    UUID categoryId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'EXPENSE', NULL, ?, NULL, false, false, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        categoryId.toString(),
        ledgerId.toString(),
        name + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return categoryId;
  }

  /** 记一笔支出并保存：金额人民币、汇率 1、备注空，本金金额为空（分类不带本金往来标记），标识由应用生成，返回标识。 */
  private UUID saveExpense(
      UUID ledgerId, String amount, LocalDate date, UUID accountId, UUID categoryId) {
    Transaction transaction =
        Transaction.record(
            UUID.randomUUID(),
            ledgerId,
            TransactionType.EXPENSE,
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
            null,
            T0);
    return transactionRepository.save(transaction).getId();
  }

  /** 记一笔转账并保存：同币种、汇率 1，返回标识。 */
  private UUID saveTransfer(UUID ledgerId, String amount, LocalDate date, UUID from, UUID to) {
    Transaction transaction =
        Transaction.transfer(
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
            from,
            to,
            null,
            null,
            null,
            T0);
    return transactionRepository.save(transaction).getId();
  }

  /** 删除但不清除（已删除未清除的口径）：逻辑删除记在聚合上再保存，没有到清除任务的阈值；删除人是造出来的真实用户（外键）。 */
  private void deleteWithoutPurging(UUID ledgerId, UUID transactionId) {
    Transaction transaction =
        transactionRepository.findByLedgerIdAndId(ledgerId, transactionId).orElseThrow();
    transaction.delete(T6, newUser());
    transactionRepository.save(transaction);
  }

  /** 对着数据库查这笔交易的 category_id（批量更新绕过持久化上下文，核对不经过仓储读聚合）。 */
  private UUID categoryIdOf(UUID transactionId) {
    String categoryId =
        jdbcTemplate.queryForObject(
            "SELECT category_id::text FROM transactions WHERE id = ?::uuid",
            String.class,
            transactionId.toString());
    return UUID.fromString(categoryId);
  }

  /** 对着数据库查这笔交易的 principal_amount：没有置上是 null，有则带数值。 */
  private BigDecimal principalAmountOf(UUID transactionId) {
    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "SELECT principal_amount::text AS principal FROM transactions WHERE id = ?::uuid",
            transactionId.toString());
    Object principal = row.get("principal");
    return principal == null ? null : new BigDecimal(principal.toString());
  }

  /** 每个用例自己造数据：名称加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
