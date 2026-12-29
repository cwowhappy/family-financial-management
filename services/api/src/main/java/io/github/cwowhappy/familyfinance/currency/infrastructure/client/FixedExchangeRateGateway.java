package io.github.cwowhappy.familyfinance.currency.infrastructure.client;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import io.github.cwowhappy.familyfinance.currency.domain.service.ExchangeRateMath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 固定表的汇率替身（决策 04，设计 5.4 节）：按代码内置的一张以人民币为基准的固定表回答任何日期的查询， 给集成测试和持续集成的整套环境用（测试规范第 49
 * 行：自动化的测试不访问真实的外部服务）。 表里的值是写死在代码里的公开测试值（1 单位外币兑换人民币；人民币自己是 1），不含真实数据。
 *
 * <p>任意的币种对都从这张表推：源币种 S → 目标币种 Q 的值是 {@code 表[S] ÷ 表[Q]}（经 {@link ExchangeRateMath#cross}，6 位小数
 * HALF_UP；S 是人民币时是倒数，相同币种是 1.000000）。 {@code base} 或任何一个 {@code quotes} 不在表里就抛网关异常——“取不到汇率”的用例就这么造。
 * 不出网、对任何日期同一个值；类本身不加 Spring 的注解，bean 由 {@code config/ExchangeConfig} 按 {@code
 * app.exchange.provider} 装配。
 */
public class FixedExchangeRateGateway implements ExchangeRateGateway {

  /** 以人民币为基准的固定表（设计 5.4 节）：1 单位外币兑换的人民币，人民币自己是 1。 */
  private static final Map<String, BigDecimal> RATES_TO_CNY =
      Map.of(
          "CNY", new BigDecimal("1"),
          "USD", new BigDecimal("7.20"),
          "EUR", new BigDecimal("7.80"),
          "JPY", new BigDecimal("0.048"),
          "HKD", new BigDecimal("0.92"),
          "GBP", new BigDecimal("9.10"));

  @Override
  public List<GatewayRate> fetch(
      LocalDate from, LocalDate to, String base, Collection<String> quotes) {
    if (quotes.isEmpty()) {
      return List.of();
    }
    BigDecimal baseRate = RATES_TO_CNY.get(base);
    if (baseRate == null) {
      throw new ExchangeRateGatewayException("固定表里没有币种：" + base, null);
    }
    for (String quote : quotes) {
      if (!RATES_TO_CNY.containsKey(quote)) {
        throw new ExchangeRateGatewayException("固定表里没有币种：" + quote, null);
      }
    }
    // 对区间里的每一天（含两头）、每一个 quote 各返回一行：按日期升序、同一天按 quotes 的迭代次序
    List<GatewayRate> rows = new ArrayList<>();
    for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
      for (String quote : quotes) {
        rows.add(
            new GatewayRate(
                date, base, quote, ExchangeRateMath.cross(baseRate, RATES_TO_CNY.get(quote))));
      }
    }
    return rows;
  }
}
