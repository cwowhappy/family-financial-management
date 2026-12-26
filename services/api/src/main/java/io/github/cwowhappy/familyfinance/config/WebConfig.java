package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.api.SameOriginRequestFilter;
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

  /** 跨站请求伪造的防护在安全过滤链里（{@code SecurityConfig}），关掉它的自动注册，免得又作为 Servlet 的过滤器被注册一遍，同一个请求过滤两次。 */
  @Bean
  FilterRegistrationBean<SameOriginRequestFilter> sameOriginRequestFilterRegistration(
      SameOriginRequestFilter sameOriginRequestFilter) {
    FilterRegistrationBean<SameOriginRequestFilter> registration =
        new FilterRegistrationBean<>(sameOriginRequestFilter);
    registration.setEnabled(false);
    return registration;
  }
}
