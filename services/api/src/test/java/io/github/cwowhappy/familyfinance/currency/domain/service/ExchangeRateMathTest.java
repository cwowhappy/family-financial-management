package io.github.cwowhappy.familyfinance.currency.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 汇率的数学：交叉相除与写入前的舍入（ {@link ExchangeRateMath} 的纯函数）。 用例是 CUR-U01、CUR-U03，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.1 节。
 *
 * <p>数值用 {@code isEqualByComparingTo} 断言、位数用 {@code scale()} 断言——“最多 6 位小数”唯一的保证层是 {@code round}（设计
 * 1.2.5 节，需求第 40 条），表上的 CHECK 防不了标度（V0010 的 {@code exchange_rate} 列踩过的坑）。
 */
class ExchangeRateMathTest {

  @ParameterizedTest(name = "{0} ÷ {1} = {2}")
  @CsvSource(
      textBlock =
          """
          7.20, 0.92, 7.826087
          0.92, 0.048, 19.166667
          0.048, 7.20, 0.006667
          7.80, 7.80, 1.000000
          """)
  @DisplayName("交叉汇率：被除数 ÷ 除数，6 位小数 HALF_UP（CUR-U01）")
  void crossDividesAndRoundsHalfUpToSixDecimals(
      String numerator, String denominator, String expected) {
    // CUR-U01（决策 01；设计 1.2.3 节）：交叉汇率 = 两条到本位币的汇率相除，相除只发生在 ExchangeRateMath 一处
    BigDecimal quotient =
        ExchangeRateMath.cross(new BigDecimal(numerator), new BigDecimal(denominator));

    assertThat(quotient).isEqualByComparingTo(expected);
    assertThat(quotient.scale()).isEqualTo(6);
  }

  @ParameterizedTest(name = "{0} → {1}（{2} 位小数）")
  @CsvSource(
      textBlock =
          """
          7.20, 7.20, 2
          0.048, 0.048, 3
          0.1234567, 0.123457, 6
          1, 1, 0
          """)
  @DisplayName("写入前的舍入：超过 6 位才 HALF_UP 舍入，位数以内原样返回、不补零（CUR-U03）")
  void roundLeavesRatesWithinSixDecimalsUntouchedAndRoundsBeyond(
      String rate, String expected, int expectedScale) {
    // CUR-U03（需求 40；设计 1.2.5 节）：只在 scale() 大于 6 时 setScale(6, HALF_UP)——
    // 不 stripTrailingZeros（7.20 仍是两位）、也不把位数补到 6（1 仍是 0 位）
    BigDecimal rounded = ExchangeRateMath.round(new BigDecimal(rate));

    assertThat(rounded).isEqualByComparingTo(expected);
    assertThat(rounded.scale()).isEqualTo(expectedScale);
  }
}
