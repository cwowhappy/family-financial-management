package io.github.cwowhappy.familyfinance.currency.infrastructure.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 汇率数据源的配置（决策 04，设计 5.3 节）：用哪个提供者（{@code frankfurter} 真实、{@code fixed} 替身）、
 * 出网的基地址和两个超时。数值放在配置里，环境之间可以不同（集成测试和 compose 的整套环境用替身， 开发和测试服务器用真实的数据源）；环境变量 {@code APP_EXCHANGE_*}
 * 经宽松绑定覆盖。
 */
@ConfigurationProperties("app.exchange")
public record ExchangeRateGatewayProperties(
    String provider, String baseUrl, int connectTimeoutMs, int readTimeoutMs) {}
