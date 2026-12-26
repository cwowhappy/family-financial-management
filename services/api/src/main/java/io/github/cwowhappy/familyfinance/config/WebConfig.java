package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.api.CurrentUserArgumentResolver;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.api.SameOriginRequestFilter;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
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
   * 安全过滤链里的四个过滤器（{@code SecurityConfig}）不作为 Servlet 的过滤器注册，免得同一个请求过滤两次： 限流（设计 2.4 节第 1 个）、同源检查（决策
   * 04）、会话认证和必须先改密码的拦截（决策 01）。和 {@code SecurityConfig} 一样，config 不引用基础设施层， 过滤器按类型是 Spring 的 {@code
   * OncePerRequestFilter}，按名字取（设计 2.4 节）。
   */
  @Bean
  FilterRegistrationBean<OncePerRequestFilter> rateLimitFilterRegistration(
      @Qualifier("rateLimitFilter") OncePerRequestFilter rateLimitFilter) {
    FilterRegistrationBean<OncePerRequestFilter> registration =
        new FilterRegistrationBean<>(rateLimitFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<SameOriginRequestFilter> sameOriginRequestFilterRegistration(
      SameOriginRequestFilter sameOriginRequestFilter) {
    FilterRegistrationBean<SameOriginRequestFilter> registration =
        new FilterRegistrationBean<>(sameOriginRequestFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<OncePerRequestFilter> sessionAuthenticationFilterRegistration(
      @Qualifier("sessionAuthenticationFilter") OncePerRequestFilter sessionAuthenticationFilter) {
    FilterRegistrationBean<OncePerRequestFilter> registration =
        new FilterRegistrationBean<>(sessionAuthenticationFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<OncePerRequestFilter> passwordChangeRequiredFilterRegistration(
      @Qualifier("passwordChangeRequiredFilter")
          OncePerRequestFilter passwordChangeRequiredFilter) {
    FilterRegistrationBean<OncePerRequestFilter> registration =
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
