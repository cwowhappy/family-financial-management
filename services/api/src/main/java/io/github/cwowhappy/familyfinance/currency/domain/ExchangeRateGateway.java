package io.github.cwowhappy.familyfinance.currency.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * 汇率的出网网关（总体架构 3.4 节防腐层预写的名字，决策 03）：取一个区间内 “base→quotes”的每日汇率。实现在 {@code
 * currency/infrastructure/client}——真实的 Frankfurter 适配器和给测试环境用的固定表替身（决策 04）， 由 {@code
 * config/ExchangeConfig} 按配置装配。应用服务只依赖这个接口，出网的细节和外部格式不进领域和应用层。
 */
public interface ExchangeRateGateway {

  /**
   * 取一个区间内 base→quotes 的每日汇率，按日期升序；外部格式不进领域模型。 请求的区间里哪一天数据源没有发布（周末本就没有），返回里就没有那一天的行； {@code quotes}
   * 为空时直接返回空列表、不发请求。取不到时抛 {@link
   * io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException}。
   */
  List<GatewayRate> fetch(LocalDate from, LocalDate to, String base, Collection<String> quotes);
}
