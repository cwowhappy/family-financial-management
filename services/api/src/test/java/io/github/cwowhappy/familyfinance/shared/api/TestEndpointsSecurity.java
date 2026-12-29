package io.github.cwowhappy.familyfinance.shared.api;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 只在测试里用的安全配置：让 {@code TestControllers} 的五个接口不要求登录，好验证参数校验和错误的响应。排在主过滤链之前。
 *
 * <p>主代码里 {@code /api/v1/test/} 开头的接口不在此列（比如测试取码的接口，设计 2.4 节），照主过滤链处理（要登录）： {@code securityMatcher}
 * 只匹配 {@code TestControllers} 自己的路径，防止主代码的接口在集成测试的上下文里被这里的 {@code permitAll} 免了登录。
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
class TestEndpointsSecurity {

  /** {@code TestControllers} 自己的五个路径（TestControllers.java），主代码的接口不在其中。 */
  private static final String[] TEST_CONTROLLER_PATHS = {
    "/api/v1/test/echo",
    "/api/v1/test/required",
    "/api/v1/test/business-rule",
    "/api/v1/test/boom",
    "/api/v1/test/json-only",
  };

  @Bean
  @Order(1)
  SecurityFilterChain testEndpointsFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher(TEST_CONTROLLER_PATHS)
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
    return http.build();
  }
}
