package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import io.github.cwowhappy.familyfinance.account.domain.WechatGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.FixedWechatGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.WechatOpenPlatformGateway;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * account 模块微信网关的装配（决策 08，设计 5.2 节）：按 {@code app.wechat.provider} 选 {@code wechat} （微信开放平台的真实网关）或
 * {@code fixed}（替身，本机开发和测试环境的缺省，显式写进 application.yml）。 别的取值启动就失败，信息里带上取值——微信来源配错是部署问题，
 * 不能悄悄落到某一个实现上。 两个网关类本身不加 Spring 的注解，装配都在这里。
 *
 * <p>真实的网关自己建 {@code RestClient}（类路径上没有现成的 {@code RestClient.Builder} bean，照 {@code ExchangeConfig}
 * 的做法）：基地址 {@code https://api.weixin.qq.com}、连接超时 3 秒、读取超时 5 秒（设计 5.1 节“出网的客户端”—— 比汇率读取的 10
 * 秒短，扫码回调的等待方是人；这两个数设计没有给配置键，不进配置）。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WechatProperties.class)
public class WechatConfig {

  /** 出网客户端的连接超时（设计 5.1 节）。 */
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

  /** 出网客户端的读取超时（设计 5.1 节）。 */
  private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

  /** 换 openid 接口的基地址。 */
  private static final String API_BASE_URL = "https://api.weixin.qq.com";

  @Bean
  WechatGateway wechatGateway(WechatProperties properties) {
    return switch (properties.provider()) {
      case "wechat" -> new WechatOpenPlatformGateway(properties, restClient());
      case "fixed" -> new FixedWechatGateway(properties);
      default ->
          throw new IllegalStateException("不认识的微信来源 app.wechat.provider：" + properties.provider());
    };
  }

  /** 出网的客户端：基地址固定，连接 3 秒、读取 5 秒（设计 5.1 节的口径，不进配置）。 */
  private RestClient restClient() {
    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(READ_TIMEOUT);
    return RestClient.builder().baseUrl(API_BASE_URL).requestFactory(requestFactory).build();
  }
}
