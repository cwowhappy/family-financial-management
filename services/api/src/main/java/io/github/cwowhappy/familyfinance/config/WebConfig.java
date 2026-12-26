package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.infrastructure.security.PasswordChangeRequiredFilter;
import io.github.cwowhappy.familyfinance.account.infrastructure.security.SessionAuthenticationFilter;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUserArgumentResolver;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.api.SameOriginRequestFilter;
import java.util.List;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 接口层的配置。 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

  private final CurrentUserArgumentResolver currentUserArgumentResolver;

  WebConfig(CurrentUserArgumentResolver currentUserArgumentResolver) {
    this.currentUserArgumentResolver = currentUserArgumentResolver;
  }

  /** 请求标识和请求日志。排在最前面，安全过滤链里的日志也能带上请求标识。 */
  @Bean
  FilterRegistrationBean<RequestIdFilter> requestIdFilterRegistration() {
    FilterRegistrationBean<RequestIdFilter> registration =
        new FilterRegistrationBean<>(new RequestIdFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }

  /**
   * 安全过滤链里的三个过滤器（{@code SecurityConfig}）不作为 Servlet 的过滤器注册，免得同一个请求过滤两次： 同源检查（决策
   * 04）、会话认证和必须先改密码的拦截（决策 01）。
   */
  @Bean
  FilterRegistrationBean<SameOriginRequestFilter> sameOriginRequestFilterRegistration(
      SameOriginRequestFilter sameOriginRequestFilter) {
    FilterRegistrationBean<SameOriginRequestFilter> registration =
        new FilterRegistrationBean<>(sameOriginRequestFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<SessionAuthenticationFilter> sessionAuthenticationFilterRegistration(
      SessionAuthenticationFilter sessionAuthenticationFilter) {
    FilterRegistrationBean<SessionAuthenticationFilter> registration =
        new FilterRegistrationBean<>(sessionAuthenticationFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<PasswordChangeRequiredFilter> passwordChangeRequiredFilterRegistration(
      PasswordChangeRequiredFilter passwordChangeRequiredFilter) {
    FilterRegistrationBean<PasswordChangeRequiredFilter> registration =
        new FilterRegistrationBean<>(passwordChangeRequiredFilter);
    registration.setEnabled(false);
    return registration;
  }

  /** 当前用户由参数解析器从认证结果里取，Controller 直接把它声明为参数（设计 2.4 节）。 */
  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(this.currentUserArgumentResolver);
  }
}
