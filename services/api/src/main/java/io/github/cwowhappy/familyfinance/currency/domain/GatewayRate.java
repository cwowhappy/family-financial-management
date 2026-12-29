package io.github.cwowhappy.familyfinance.currency.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 网关自己的返回类型（设计 1.2.4 节）：数据源发布的“base→quote”一天的汇率。 外部数据源的形状只到这里为止，不进领域模型——{@link ExchangeRateGateway}
 * 的实现把外部格式翻译成它， 应用服务只认它。字段名和数据源的响应一致，网关直接反序列化。
 */
public record GatewayRate(LocalDate date, String base, String quote, BigDecimal rate) {}
