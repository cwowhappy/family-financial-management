package io.github.cwowhappy.familyfinance.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 金额值对象。规则见代码规范 2.2 和总览的 GR-13。 */
class MoneyTest {

  @Test
  @DisplayName("用字符串构造金额，不经过浮点数")
  void buildsFromString() {
    Money money = Money.of("1234.56", "CNY");
    assertThat(money.amount()).isEqualByComparingTo("1234.56");
    assertThat(money.currency()).isEqualTo("CNY");
  }

  @Test
  @DisplayName("相加：保留较多的小数位")
  void addKeepsTheLargerScale() {
    Money sum = Money.of("1.5", "CNY").add(Money.of("2.25", "CNY"));
    assertThat(sum.amount()).isEqualTo(new BigDecimal("3.75"));
    assertThat(sum.currency()).isEqualTo("CNY");
  }

  @Test
  @DisplayName("相减和取负")
  void subtractsAndNegates() {
    Money difference = Money.of("10.00", "USD").subtract(Money.of("3.20", "USD"));
    assertThat(difference.amount()).isEqualByComparingTo("6.80");
    assertThat(difference.negate().isNegative()).isTrue();
  }

  @Test
  @DisplayName("币种不同不能运算")
  void rejectsDifferentCurrencies() {
    Money cny = Money.of("1.00", "CNY");
    Money usd = Money.of("1.00", "USD");
    assertThatIllegalArgumentException().isThrownBy(() -> cny.add(usd));
    assertThatIllegalArgumentException().isThrownBy(() -> cny.subtract(usd));
    assertThatIllegalArgumentException().isThrownBy(() -> cny.compareTo(usd));
  }

  @ParameterizedTest(name = "{0} × {1}（{2} 位）= {3}")
  @CsvSource(
      textBlock =
          """
          7.20,     100,   2, 720.00
          0.048,    1000,  2, 48.00
          7.826087, 1000,  2, 7826.09
          0.048,    10000, 0, 480
          7.1234567, 100,  3, 712.346
          """)
  @DisplayName("折算：乘以系数，按传入的小数位 HALF_UP 舍入——中间值不舍入、只在落值时舍入（FX-U04）")
  void multiplyRoundsHalfUpAtTheGivenScale(
      String amount, String factor, int scale, String expected) {
    // FX-U04（需求 39；决策 09；设计 1.4.3 节）：折算只有 multiply(factor, scale, roundingMode) 一条路，
    // scale 由调用方按目标币种的小数位传；CONVERTED_SCALE 和 convert 已随决策 09 删除
    Money converted =
        Money.of(amount, "USD").multiply(new BigDecimal(factor), scale, RoundingMode.HALF_UP);
    assertThat(converted.amount())
        .as("金额 %s × 系数 %s 按 %s 位", amount, factor, scale)
        .isEqualByComparingTo(expected);
    assertThat(converted.amount().scale()).isEqualTo(scale);
  }

  @Test
  @DisplayName("乘法：按给定的位数和舍入方式")
  void multiplyUsesGivenScaleAndRounding() {
    Money money = Money.of("2.675", "CNY");
    assertThat(money.multiply(BigDecimal.ONE, 2, RoundingMode.HALF_EVEN).amount())
        .isEqualByComparingTo("2.68");
    assertThat(money.multiply(new BigDecimal("3"), 1, RoundingMode.DOWN).amount())
        .isEqualByComparingTo("8.0");
  }

  @Test
  @DisplayName("币种必须是 ISO 4217 的三位大写代码")
  void validatesCurrencyCode() {
    assertThatIllegalArgumentException().isThrownBy(() -> Money.of("1.00", "cny"));
    assertThatIllegalArgumentException().isThrownBy(() -> Money.of("1.00", "CN"));
    assertThatIllegalArgumentException().isThrownBy(() -> Money.of("1.00", "CNYY"));
  }

  @Test
  @DisplayName("金额和币种不能为空")
  void rejectsNulls() {
    assertThatNullPointerException().isThrownBy(() -> Money.of("1.00", null));
    assertThatNullPointerException().isThrownBy(() -> new Money(null, "CNY"));
  }

  @Test
  @DisplayName("值对象按属性判等")
  void equalsByValue() {
    assertThat(Money.of("1.50", "CNY")).isEqualTo(new Money(new BigDecimal("1.50"), "CNY"));
    assertThat(Money.of("1.50", "CNY")).isNotEqualTo(Money.of("1.50", "USD"));
  }

  @Test
  @DisplayName("比较和判断：按数值看，不看小数位")
  void comparesByValue() {
    Money money = Money.of("1.0", "CNY");
    assertThat(money.compareTo(Money.of("1.00", "CNY"))).isZero();
    assertThat(money.isPositive()).isTrue();
    assertThat(money.isNegative()).isFalse();
    assertThat(Money.of("0.00", "CNY").isZero()).isTrue();
  }

  @ParameterizedTest
  @CsvSource({"0, false, false, true", "1, true, false, false", "-1, false, true, false"})
  @DisplayName("判断正、负、零")
  void checksSign(String amount, boolean positive, boolean negative, boolean zero) {
    Money money = Money.of(amount, "CNY");

    assertThat(money.isPositive()).isEqualTo(positive);
    assertThat(money.isNegative()).isEqualTo(negative);
    assertThat(money.isZero()).isEqualTo(zero);
  }

  @Test
  @DisplayName("负的缩放位数规范成 0")
  void normalizesNegativeScale() {
    assertThat(new Money(new BigDecimal("1E+3"), "CNY").amount()).isEqualByComparingTo("1000");
  }
}
