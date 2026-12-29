package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 手续费的差额（需求 25；F-005 决策 17；设计 1.4.2 节）：实扣金额减去“原币金额 × 汇率”折算出来的金额。 纯函数，不在领域层加 Spring 注解（全局约束的分层一节）。
 *
 * <p>折算值先按账户币种的小数位 {@code HALF_UP} 舍入、再和实扣比（决策 17 的“先舍再比”）： 差额 = 实扣 − 舍入后的折算值；中间值不舍入、只在落值时舍入 （决策
 * 09），结果的标度就是账户币种的小数位。 差额大于 0 才有手续费可记，差额 ≤ 0 时请求带了 {@code recordFee} 由应用服务拦（设计 1.4.2 节）。
 */
public final class FeeDifference {

  private FeeDifference() {}

  /**
   * 差额 = 实扣 −（原币金额 × 汇率，按账户币种的小数位 {@code HALF_UP} 舍入）。
   *
   * @param amount 原币金额（交易的币种）
   * @param exchangeRate 原币→账户币种的汇率（外币消费的表单上那条）
   * @param settledAmount 实际扣款金额（账户的币种）
   * @param accountCurrencyDecimals 账户币种允许的小数位（决策 12，由应用服务传入）
   * @return 差额，标度是账户币种的小数位；大于 0 才有手续费可记
   */
  public static BigDecimal of(
      Money amount, BigDecimal exchangeRate, Money settledAmount, int accountCurrencyDecimals) {
    Objects.requireNonNull(amount, "原币金额不能为空");
    Objects.requireNonNull(exchangeRate, "汇率不能为空");
    Objects.requireNonNull(settledAmount, "实际扣款金额不能为空");
    Money converted = amount.multiply(exchangeRate, accountCurrencyDecimals, RoundingMode.HALF_UP);
    return settledAmount.amount().subtract(converted.amount());
  }
}
