package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 手续费的差额（F-005 决策 17；设计 1.4.2 节）：折算值先按账户币种的小数位 {@code HALF_UP} 舍入、再和实扣比（先舍再比）。 用例是 FX-U05，见
 * features/F-005-multi-currency/test-cases/外币记账.md 第 1 章。
 */
class FeeDifferenceTest {

  /** FX-U05 的底子：原币 100（美元）、汇率 7.20（美元→人民币）、账户币种人民币 2 位。 */
  private static final Money HUNDRED_USD = Money.of("100", "USD");

  private static final BigDecimal RATE_7_20 = new BigDecimal("7.20");

  @ParameterizedTest(name = "{0}")
  @MethodSource("differenceRows")
  @DisplayName("差额先舍再比：折算值按账户币种的小数位舍入后再减（FX-U05）")
  void differenceRoundsBeforeComparing(
      String description,
      BigDecimal exchangeRate,
      Money settledAmount,
      int accountCurrencyDecimals,
      String expectedDifference) {
    BigDecimal difference =
        FeeDifference.of(HUNDRED_USD, exchangeRate, settledAmount, accountCurrencyDecimals);

    assertThat(difference).isEqualByComparingTo(expectedDifference);
    assertThat(difference.scale()).as("结果的标度是账户币种的小数位").isEqualTo(accountCurrencyDecimals);
  }

  static Stream<Arguments> differenceRows() {
    return Stream.of(
        // 100 × 7.20 = 720.00（先舍成 2 位），实扣 720.50 → 差额 0.50（记手续费）
        arguments("实扣 720.50：差额 0.50", RATE_7_20, Money.of("720.50", "CNY"), 2, "0.50"),
        // 实扣 720.00 → 差额 0（不记，带了 recordFee 要拦）
        arguments("实扣 720.00：差额 0", RATE_7_20, Money.of("720.00", "CNY"), 2, "0"),
        // 实扣 719.99 → 差额 −0.01（不记，带了 recordFee 要拦）
        arguments("实扣 719.99：差额 −0.01", RATE_7_20, Money.of("719.99", "CNY"), 2, "-0.01"),
        // 账户币种 0 位（日元）：100 × 0.048 = 4.80 → 先舍成 5，实扣 6 → 差额 1
        arguments(
            "账户币种 0 位：100 × 0.048 = 4.80 舍成 5，实扣 6 → 差额 1",
            new BigDecimal("0.048"),
            Money.of("6", "JPY"),
            0,
            "1"));
  }

  @Test
  @DisplayName("参数都是必填的：缺了抛 NullPointerException（调用方的程序错误，不静默）")
  void rejectsMissingArguments() {
    assertThatNullPointerException()
        .isThrownBy(() -> FeeDifference.of(null, RATE_7_20, Money.of("720.50", "CNY"), 2));
    assertThatNullPointerException()
        .isThrownBy(() -> FeeDifference.of(HUNDRED_USD, null, Money.of("720.50", "CNY"), 2));
    assertThatNullPointerException()
        .isThrownBy(() -> FeeDifference.of(HUNDRED_USD, RATE_7_20, null, 2));
  }
}
