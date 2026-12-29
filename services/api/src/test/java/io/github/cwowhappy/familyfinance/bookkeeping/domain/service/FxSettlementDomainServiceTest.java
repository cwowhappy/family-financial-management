package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 汇兑损益的差额与目标状态（F-005 决策 06、09；设计 1.4.5 节）：差额三态、反算汇率、按汇率算转入金额。 用例是 TRF-U01、TRF-U03，见
 * features/F-005-multi-currency/test-cases/跨币种转账.md 第 1 章。
 */
class FxSettlementDomainServiceTest {

  /** TRF-U01 的底子：两腿都是本位币（人民币），转出腿 100.00。 */
  private static final Money FROM_LEG_100 = Money.of("100.00", "CNY");

  @ParameterizedTest(name = "{0}")
  @MethodSource("settleRows")
  @DisplayName("差额三态：大于 0 是收入、小于 0 是支出（金额取绝对值）、等于 0 不生成（TRF-U01）")
  void settleCoversThreeDirections(
      String description,
      Money toLegBase,
      Money fromLegBase,
      TransactionType expectedType,
      String expectedAmount) {
    Optional<FxSettlementDomainService.FxSettlement> settlement =
        FxSettlementDomainService.settle(toLegBase, fromLegBase);

    if (expectedType == null) {
      assertThat(settlement).as("%s：差额为 0 不生成", description).isEmpty();
      return;
    }
    assertThat(settlement).as("%s：差额不是 0 要生成", description).isPresent();
    assertThat(settlement.get().type()).as("%s：方向", description).isEqualTo(expectedType);
    assertThat(settlement.get().amount())
        .as("%s：差额的绝对值", description)
        .isEqualByComparingTo(expectedAmount);
  }

  static Stream<Arguments> settleRows() {
    return Stream.of(
        // 转入腿 100.01 − 转出腿 100.00 = +0.01 → 收入 0.01（TRF-I02 的两腿）
        arguments(
            "转入腿多 0.01：收入 0.01",
            Money.of("100.01", "CNY"),
            FROM_LEG_100,
            TransactionType.INCOME,
            "0.01"),
        // 转入腿 93.60 − 100.00 = −6.40 → 支出 6.40（取绝对值，TRF-I09 ③ 的两腿）
        arguments(
            "转入腿少 6.40：支出 6.40",
            Money.of("93.60", "CNY"),
            FROM_LEG_100,
            TransactionType.EXPENSE,
            "6.40"),
        // 两腿相等：差额 0，不生成（TRF-I01、TRF-I11）
        arguments("两腿相等：不生成", Money.of("48.00", "CNY"), Money.of("48.00", "CNY"), null, null));
  }

  @Test
  @DisplayName("两腿的币种不同：IllegalArgumentException，调用方的程序错误（都是本位币）")
  void settleRejectsDifferentCurrencies() {
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            FxSettlementDomainService.settle(Money.of("100.00", "CNY"), Money.of("100.00", "USD")))
        .withMessageContaining("同一个币种");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("conversionRateRows")
  @DisplayName("反算汇率 = 转入金额 ÷ 转出金额，6 位小数 HALF_UP（TRF-U03）")
  void conversionRateDividesToAmountByFromAmount(
      String description, String fromAmount, String toAmount, String expectedRate) {
    BigDecimal rate =
        FxSettlementDomainService.conversionRateOf(
            Money.of(fromAmount, "CNY"), Money.of(toAmount, "USD"));

    assertThat(rate).as("%s", description).isEqualByComparingTo(expectedRate);
  }

  static Stream<Arguments> conversionRateRows() {
    return Stream.of(
        // 14.00 ÷ 100 = 0.14（TRF-I03 的反算）
        arguments("转入 14.00：汇率 0.14", "100", "14.00", "0.14"),
        // 13.89 ÷ 100 = 0.1389（TRF-U03 的第二行、TRF-I05 的反算）
        arguments("转入 13.89：汇率 0.1389", "100", "13.89", "0.1389"),
        // 除不尽的舍到 6 位：1000 ÷ 7 = 142.857142857… → 142.857143
        arguments("除不尽舍到 6 位", "7", "1000", "142.857143"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("toAmountRows")
  @DisplayName("按汇率算转入金额：转出金额 × 汇率，按转入币种的小数位 HALF_UP（TRF-I04）")
  void toAmountMultipliesAndRoundsByToCurrencyDecimals(
      String description,
      String fromAmount,
      String conversionRate,
      int toDecimals,
      String expected) {
    Money toAmount =
        FxSettlementDomainService.toAmountOf(
            Money.of(fromAmount, "CNY"), new BigDecimal(conversionRate), toDecimals);

    assertThat(toAmount.amount()).as("%s", description).isEqualByComparingTo(expected);
    assertThat(toAmount.currency()).as("转入金额的币种是转入币种").isEqualTo("CNY");
  }

  static Stream<Arguments> toAmountRows() {
    return Stream.of(
        // 100 × 0.15 = 15.00（转入币种 2 位，TRF-I04）
        arguments("100 × 0.15 两位：15.00", "100", "0.15", 2, "15.00"),
        // 1000 × 0.048 = 48（转入币种 0 位，TRF-I09 ② 的补全）
        arguments("1000 × 0.048 零位：48", "1000", "0.048", 0, "48"),
        // 100 × 0.138889 = 13.8889 → 13.89（按转入币种 2 位舍入，TRF-I02）
        arguments("100 × 0.138889 两位：13.89", "100", "0.138889", 2, "13.89"));
  }

  @Test
  @DisplayName("参数都是必填的：缺了抛 NullPointerException（调用方的程序错误，不静默）")
  void rejectsMissingArguments() {
    assertThatNullPointerException()
        .isThrownBy(() -> FxSettlementDomainService.settle(null, Money.of("100.00", "CNY")));
    assertThatNullPointerException()
        .isThrownBy(() -> FxSettlementDomainService.settle(Money.of("100.00", "CNY"), null));
    assertThatNullPointerException()
        .isThrownBy(
            () -> FxSettlementDomainService.conversionRateOf(null, Money.of("14.00", "USD")));
    assertThatNullPointerException()
        .isThrownBy(() -> FxSettlementDomainService.conversionRateOf(Money.of("100", "CNY"), null));
    assertThatNullPointerException()
        .isThrownBy(() -> FxSettlementDomainService.toAmountOf(null, BigDecimal.ONE, 2));
    assertThatNullPointerException()
        .isThrownBy(() -> FxSettlementDomainService.toAmountOf(Money.of("100", "CNY"), null, 2));
  }
}
