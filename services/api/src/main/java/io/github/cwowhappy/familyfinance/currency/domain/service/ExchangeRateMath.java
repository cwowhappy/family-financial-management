package io.github.cwowhappy.familyfinance.currency.domain.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 汇率的数学：交叉相除与写入前的舍入（决策 01；设计 1.2.3、1.2.5 节）。纯静态函数、私有的构造器， 不装配成 bean、不加 Spring
 * 的注解——相除和舍入只发生在这里，口径集中一处。
 *
 * <p>舍入一律 6 位小数 {@code HALF_UP}：交叉汇率是“两条到本位币的汇率相除”； 写入前的舍入是“最多 6 位小数”唯一的保证层（需求第 40 条）—— 表上的 {@code
 * CHECK} 防不了标度，带标度的 {@code numeric} 列存入的值一律补齐到声明的标度， {@code scale()} 区分不了写入精度（V0010 的 {@code
 * exchange_rate} 列踩过的坑）。
 */
public final class ExchangeRateMath {

  /** 交叉汇率和写入前舍入共用的小数位（设计 1.2.3 节）。 */
  private static final int RATE_SCALE = 6;

  private ExchangeRateMath() {}

  /** 交叉汇率：被除数 ÷ 除数，6 位小数 HALF_UP。 */
  public static BigDecimal cross(BigDecimal numerator, BigDecimal denominator) {
    Objects.requireNonNull(numerator, "被除数不能为空");
    Objects.requireNonNull(denominator, "除数不能为空");
    return numerator.divide(denominator, RATE_SCALE, RoundingMode.HALF_UP);
  }

  /**
   * 写入前的舍入：最多 6 位小数 HALF_UP，只去尾不动有效数字——“最多 6 位小数”唯一的保证层。 只在 {@code scale()} 大于 6 时舍入，否则原样返回：
   * 不削掉列补的尾零（7.20 还是两位）、也不把位数补到 6（1 还是 0 位）。
   */
  public static BigDecimal round(BigDecimal rate) {
    Objects.requireNonNull(rate, "汇率不能为空");
    return rate.scale() > RATE_SCALE ? rate.setScale(RATE_SCALE, RoundingMode.HALF_UP) : rate;
  }
}
