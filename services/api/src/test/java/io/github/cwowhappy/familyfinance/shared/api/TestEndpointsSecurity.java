package io.github.cwowhappy.familyfinance.shared.api;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** 只在测试里用的安全配置：让 {@code /api/v1/test/**} 不要求登录，好验证参数校验和错误的响应。排在主过滤链之前。 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
class TestEndpointsSecurity {

  @Bean
  @Order(1)
  SecurityFilterChain testEndpointsFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/api/v1/test/**")
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
    return http.build();
  }
}
