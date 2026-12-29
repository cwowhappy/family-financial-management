package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.AliyunSmsGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.FixedSmsGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.client.SmsProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * account 模块短信网关的装配（决策 08，设计 5.2 节）：按 {@code app.sms.provider} 选 {@code aliyun} （真实的短信服务）或 {@code
 * fixed}（替身，本机开发和测试环境的缺省，显式写进 application.yml）。别的取值启动就失败， 信息里带上取值——短信来源配错是部署问题，不能悄悄落到某一个实现上。
 *
 * <p>替身只有一个实例：{@code fixedSmsGateway} 建出来的那一个， {@code smsGateway} 和 {@code sentSmsCodes} 两个 bean
 * 都指它（发送和取码共用同一个内存表）。 替身的类同时实现两个端口，三个名字的运行时类型互相重叠，按类型找 bean 会同时命中几个名字，所以 {@code smsGateway} 标了
 * {@code @Primary}： 按端口注入时以它为准，拿到的还是同一个实例。真实装配下只有 {@code smsGateway} 一个 bean、没有 {@link
 * SentSmsCodes}， 只在替身下装配的测试取码接口也不注册（路径 404，真实环境暴露不了验证码）。两个网关类本身不加 Spring 的注解，装配都在这里。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SmsProperties.class)
public class SmsConfig {

  /** 替身的实例：{@code smsGateway} 和 {@code sentSmsCodes} 指的都是它。 */
  @Bean
  @ConditionalOnProperty(name = "app.sms.provider", havingValue = "fixed")
  FixedSmsGateway fixedSmsGateway() {
    return new FixedSmsGateway();
  }

  @Bean
  @Primary
  SmsGateway smsGateway(SmsProperties properties, ObjectProvider<FixedSmsGateway> fixedGateway) {
    return switch (properties.provider()) {
      case "aliyun" -> new AliyunSmsGateway(properties);
      case "fixed" -> fixedGateway.getObject();
      default ->
          throw new IllegalStateException("不认识的短信来源 app.sms.provider：" + properties.provider());
    };
  }

  /** 测试取码的端口：只在替身下有 bean，指的就是替身网关那个实例（经 @Primary 的 {@code smsGateway} 取它，同一个对象）。 */
  @Bean
  @ConditionalOnProperty(name = "app.sms.provider", havingValue = "fixed")
  SentSmsCodes sentSmsCodes(SmsGateway smsGateway) {
    if (!(smsGateway instanceof FixedSmsGateway fixed)) {
      throw new IllegalStateException("app.sms.provider=fixed 时 SmsGateway 应该是替身网关");
    }
    return fixed;
  }
}
