package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

/**
 * 汇兑损益的差额与目标状态（需求 31、33；F-005 决策 06、09；设计 1.4.5 节）：跨币种转账的两腿各按自己币种到本位币的汇率折算之后， 差额 = 转入腿本位币金额 −
 * 转出腿本位币金额——大于 0 记收入（分类“汇兑收益”），小于 0 记支出（分类“汇兑损失”）， 金额取绝对值；等于 0 不生成（需求 33）。纯函数，不在领域层加 Spring
 * 注解（全局约束的分层一节），照 {@link FeeDifference} 的写法。
 *
 * <p>分类不在结果里：收益、损失各落在哪个预置分类由应用服务按类型经 {@code PresetCategoryLocator} 找（F-005 决策 18）， 这里只给类型和金额。 差额按
 * {@code BigDecimal.subtract} 算，结果的标度取两腿里较大的、不再舍入——两腿各自已经按本位币的小数位舍过（决策 09 的“中间值不舍入、只在落值时舍入”）。
 * 反算的汇率和按汇率算的转入金额是同一节里的两个纯函数： {@link #conversionRateOf} 以转入金额为准时反算（6 位小数 {@code HALF_UP}）， {@link
 * #toAmountOf} 按汇率算默认的转入金额（按转入币种的小数位舍入）。
 */
public final class FxSettlementDomainService {

  private FxSettlementDomainService() {}

  /**
   * 汇兑损益的目标状态：类型（收入或支出）和金额（正数，差额的绝对值）。差额为 0 时 {@link #settle} 返回空，不构造这个记录。
   *
   * @param type 收入（汇兑收益）或支出（汇兑损失）
   * @param amount 差额的绝对值，按账本的本位币
   */
  public record FxSettlement(TransactionType type, BigDecimal amount) {}

  /**
   * 差额 = 转入腿本位币金额 − 转出腿本位币金额：大于 0 是收入（“汇兑收益”），小于 0 是支出（“汇兑损失”），金额取绝对值；等于 0 是空（需求 33）。
   *
   * @param toLegBase 转入腿的本位币金额（转入金额 × 转入币种→本位币，已按本位币的小数位舍入）
   * @param fromLegBase 转出腿的本位币金额（转出金额 × 转出币种→本位币，已按本位币的小数位舍入）
   * @return 目标状态；差额为 0 时为空
   * @throws IllegalArgumentException 两腿的币种不同——都是本位币，不同是调用方的程序错误
   */
  public static Optional<FxSettlement> settle(Money toLegBase, Money fromLegBase) {
    Objects.requireNonNull(toLegBase, "转入腿的本位币金额不能为空");
    Objects.requireNonNull(fromLegBase, "转出腿的本位币金额不能为空");
    if (!toLegBase.currency().equals(fromLegBase.currency())) {
      throw new IllegalArgumentException(
          "两腿的本位币金额必须是同一个币种：" + fromLegBase.currency() + " 和 " + toLegBase.currency());
    }
    // subtract 的结果的标度自动取两腿里较大的，不再舍入（两腿各自已经舍过）
    BigDecimal difference = toLegBase.amount().subtract(fromLegBase.amount());
    if (difference.signum() > 0) {
      return Optional.of(new FxSettlement(TransactionType.INCOME, difference));
    }
    if (difference.signum() < 0) {
      return Optional.of(new FxSettlement(TransactionType.EXPENSE, difference.negate()));
    }
    return Optional.empty();
  }

  /**
   * 反算：转出→转入的汇率 = 转入金额 ÷ 转出金额，6 位小数 {@code HALF_UP}（TRF-U03）。 请求只给转入金额（或两个都给、以转入金额为准）时用，来源记 {@code
   * MANUAL}。
   *
   * @param fromAmount 转出金额（转出账户的币种）
   * @param toAmount 转入金额（转入账户的币种，用户给的）
   * @return 反算出的汇率
   */
  public static BigDecimal conversionRateOf(Money fromAmount, Money toAmount) {
    Objects.requireNonNull(fromAmount, "转出金额不能为空");
    Objects.requireNonNull(toAmount, "转入金额不能为空");
    return toAmount.amount().divide(fromAmount.amount(), 6, RoundingMode.HALF_UP);
  }

  /**
   * 按汇率算转入金额：转出金额 × 汇率，按转入币种的小数位 {@code HALF_UP}（TRF-I04 的 100 × 0.15 = 15.00）。 请求没给转入金额时用它落默认值（决策
   * 09：中间值不舍入、只在落值时舍入）。
   *
   * @param fromAmount 转出金额（转出账户的币种）
   * @param conversionRate 转出币种→转入币种的汇率
   * @param toCurrencyDecimals 转入币种允许的小数位（决策 12，由应用服务传入）
   * @return 转入金额，按转入币种
   */
  public static Money toAmountOf(
      Money fromAmount, BigDecimal conversionRate, int toCurrencyDecimals) {
    Objects.requireNonNull(fromAmount, "转出金额不能为空");
    Objects.requireNonNull(conversionRate, "转出→转入的汇率不能为空");
    return fromAmount.multiply(conversionRate, toCurrencyDecimals, RoundingMode.HALF_UP);
  }
}
