package io.github.cwowhappy.familyfinance.shared.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 金额：数额加币种。值对象，不可变，按属性判等（代码规范 3.7）。
 *
 * <p>金额一律用 {@link BigDecimal}，不用浮点数（代码规范 2.2）。 折算只有 {@link #multiply} 一条路（决策 09）：小数位由调用方按目标币种传入、
 * 舍入方式由调用方指定——中间值不舍入、只在落值时舍入；“汇率必须为正” 的检查在汇率的入口（网关和请求校验），不在这里。
 */
public record Money(BigDecimal amount, String currency) {

  private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

  public Money {
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(currency, "币种不能为空");
    if (!CURRENCY_CODE.matcher(currency).matches()) {
      throw new IllegalArgumentException("币种必须是 ISO 4217 的三位大写代码：" + currency);
    }
    if (amount.scale() < 0) {
      amount = amount.setScale(0);
    }
  }

  /** 用十进制的字符串构造金额，不经过浮点数。 */
  public static Money of(String amount, String currency) {
    return new Money(new BigDecimal(amount), currency);
  }

  /** 相加。币种必须相同。 */
  public Money add(Money other) {
    requireSameCurrency(other);
    return new Money(amount.add(other.amount), currency);
  }

  /** 相减。币种必须相同。 */
  public Money subtract(Money other) {
    requireSameCurrency(other);
    return new Money(amount.subtract(other.amount), currency);
  }

  public Money negate() {
    return new Money(amount.negate(), currency);
  }

  /**
   * 乘以一个系数，保留 scale 位小数。舍入的方式由调用方指定——折算时按目标币种的小数位传、一律 {@code HALF_UP}（决策 09；需求 39）。
   *
   * @throws ArithmeticException scale 为负
   */
  public Money multiply(BigDecimal factor, int scale, RoundingMode roundingMode) {
    Objects.requireNonNull(factor, "系数不能为空");
    Objects.requireNonNull(roundingMode, "舍入方式不能为空");
    return new Money(amount.multiply(factor).setScale(scale, roundingMode), currency);
  }

  public boolean isNegative() {
    return amount.signum() < 0;
  }

  public boolean isPositive() {
    return amount.signum() > 0;
  }

  public boolean isZero() {
    return amount.signum() == 0;
  }

  /** 比较数额。币种必须相同。 */
  public int compareTo(Money other) {
    requireSameCurrency(other);
    return amount.compareTo(other.amount);
  }

  private void requireSameCurrency(Money other) {
    if (!currency.equals(other.currency)) {
      throw new IllegalArgumentException("币种不同，不能运算：" + currency + " 和 " + other.currency);
    }
  }
}
