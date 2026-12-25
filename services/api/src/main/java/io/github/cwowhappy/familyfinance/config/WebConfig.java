package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** 接口层的配置。 */
@Configuration(proxyBeanMethods = false)
public class WebConfig {

  /** 请求标识和请求日志。排在最前面，安全过滤链里的日志也能带上请求标识。 */
  @Bean
  FilterRegistrationBean<RequestIdFilter> requestIdFilterRegistration() {
    FilterRegistrationBean<RequestIdFilter> registration =
        new FilterRegistrationBean<>(new RequestIdFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }
}
