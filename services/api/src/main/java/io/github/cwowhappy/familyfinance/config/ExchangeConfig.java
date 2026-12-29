package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.infrastructure.client.ExchangeRateGatewayProperties;
import io.github.cwowhappy.familyfinance.currency.infrastructure.client.FixedExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.infrastructure.client.FrankfurterExchangeRateGateway;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * currency 模块出网网关的装配（决策 03、04，设计 5.2 节）：按 {@code app.exchange.provider} 选 {@code
 * frankfurter}（真实的数据源）或 {@code fixed}（固定表的替身，集成测试和 compose 的整套环境用）。
 * 别的取值启动就失败，信息里带上取值——汇率源配错是部署问题，不能悄悄落到某一个实现上。
 *
 * <p>真实的网关自己建 {@code RestClient}（类路径上没有现成的 {@code RestClient.Builder} bean）： 基地址、连接超时 3 秒、读取超时 10
 * 秒都从 {@link ExchangeRateGatewayProperties} 取（ {@code JdkClientHttpRequestFactory} + JDK 的 {@link
 * HttpClient}；不配连接池——每日任务最多一两个请求）。两个网关类本身不加 Spring 的注解，装配都在这里。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ExchangeRateGatewayProperties.class)
public class ExchangeConfig {

  @Bean
  ExchangeRateGateway exchangeRateGateway(ExchangeRateGatewayProperties properties) {
    return switch (properties.provider()) {
      case "frankfurter" -> new FrankfurterExchangeRateGateway(restClient(properties));
      case "fixed" -> new FixedExchangeRateGateway();
      default ->
          throw new IllegalStateException(
              "不认识的汇率来源 app.exchange.provider：" + properties.provider());
    };
  }

  /** 出网的客户端：基地址和两个超时来自配置（设计 5.2 节）。 */
  private RestClient restClient(ExchangeRateGatewayProperties properties) {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
            .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMs()));
    return RestClient.builder()
        .baseUrl(properties.baseUrl())
        .requestFactory(requestFactory)
        .build();
  }
}
