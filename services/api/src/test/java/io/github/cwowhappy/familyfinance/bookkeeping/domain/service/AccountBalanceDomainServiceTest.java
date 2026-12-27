package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 余额和信用卡额度的计算（设计 1.2 节的领域服务）。用例是 ACT-U12、ACT-U13，见 test-cases/资金账户.md。
 *
 * <p>金额全部用 {@link BigDecimal}，断言用比较数值的 {@code isEqualByComparingTo}（代码规范 2.2）。 余额可以为负（FS-ACT-03
 * 异常与边界：标红提示，不阻止），可用额度可以为负（超限）。
 */
class AccountBalanceDomainServiceTest {

  private static final AccountBalanceDomainService SERVICE = new AccountBalanceDomainService();

  /** 用例里的账本 P。 */
  private static final UUID LEDGER_P = UUID.randomUUID();

  /** 用例里的时刻，账户的创建时间。 */
  private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

  /** ACT-U13 用的信用卡额度：10000。 */
  private static final BigDecimal CREDIT_LIMIT = new BigDecimal("10000");

  /** 造一个现金账户，期初余额照参数。 */
  private static Account cashAccount(String openingBalance) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER_P,
        "现金账户",
        AccountType.CASH,
        "CNY",
        null,
        0,
        Money.of(openingBalance, "CNY"),
        LocalDate.of(2026, 12, 1),
        null,
        null,
        NOW);
  }

  /** 造一张信用卡，期初欠款照参数，额度 10000（ACT-U13）。 */
  private static Account creditAccount(String openingBalance) {
    return Account.create(
        UUID.randomUUID(),
        LEDGER_P,
        "信用卡",
        AccountType.CREDIT_CARD,
        "CNY",
        null,
        0,
        Money.of(openingBalance, "CNY"),
        LocalDate.of(2026, 12, 1),
        CreditTerms.of(CREDIT_LIMIT, 1, 1, null),
        null,
        NOW);
  }

  /** 四项交易的合计（本币金额），账本里只有一个账户时账户标识不影响计算。 */
  private static TransactionSums sums(String income, String expense, String out, String in) {
    return new TransactionSums(
        UUID.randomUUID(),
        new BigDecimal(income),
        new BigDecimal(expense),
        new BigDecimal(out),
        new BigDecimal(in));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("balancesAndOutstandings")
  @DisplayName("余额和欠款：现金按期初+收入−支出−转出+转入，信用按期初欠款（ACT-U12）")
  void balanceAndOutstandingFollowBr06AndBr07(
      String description, Account account, TransactionSums sums, String expected) {
    // ACT-U12（BR-06、BR-07；FS-ACT-03 处理逻辑第 1、2 步；验收 11、12），表驱动；
    // 现金账户算余额，信用卡算欠款（本 feature 没有让欠款变化的交易，M2 再加项）
    BigDecimal computed =
        account.isCash() ? SERVICE.cashBalance(account, sums) : SERVICE.outstanding(account, sums);

    assertThat(computed).isEqualByComparingTo(expected);
  }

  static Stream<Arguments> balancesAndOutstandings() {
    return Stream.of(
        arguments(
            "期初 100 +（收入 50、支出 30、转出 20、转入 10）= 110",
            cashAccount("100"),
            sums("50", "30", "20", "10"),
            "110"),
        arguments(
            "期初 100 +（支出 150）= −50，余额允许为负", cashAccount("100"), sums("0", "150", "0", "0"), "-50"),
        arguments("期初 0 +（全 0）= 0", cashAccount("0"), sums("0", "0", "0", "0"), "0"),
        arguments("信用卡期初欠款 200，没有交易，欠款 200", creditAccount("200"), sums("0", "0", "0", "0"), "200"),
        arguments(
            "信用卡期初欠款 −200（多缴），没有交易，欠款 −200",
            creditAccount("-200"),
            sums("0", "0", "0", "0"),
            "-200"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creditUsages")
  @DisplayName("已用额度是欠款和 0 里取大的，可用额度是额度减欠款（ACT-U13）")
  void creditUsageFollowsFsAct03(
      String description, BigDecimal outstanding, String expectedUsed, String expectedAvailable) {
    // ACT-U13（FS-ACT-03 处理逻辑第 4 步；验收 14），表驱动：额度 10000
    CreditTerms terms = CreditTerms.of(CREDIT_LIMIT, 1, 1, null);

    assertThat(SERVICE.usedCredit(terms, outstanding)).isEqualByComparingTo(expectedUsed);
    assertThat(SERVICE.availableCredit(terms, outstanding)).isEqualByComparingTo(expectedAvailable);
  }

  static Stream<Arguments> creditUsages() {
    return Stream.of(
        arguments("欠款 0：已用 0，可用 10000", new BigDecimal("0"), "0", "10000"),
        arguments("欠款 200：已用 200，可用 9800", new BigDecimal("200"), "200", "9800"),
        arguments("欠款 10000：已用 10000，可用 0", new BigDecimal("10000"), "10000", "0"),
        arguments("欠款 10500：已用 10500，可用 −500（超限）", new BigDecimal("10500"), "10500", "-500"),
        arguments("欠款 −200（多缴）：已用 0，可用 10200", new BigDecimal("-200"), "0", "10200"));
  }
}
