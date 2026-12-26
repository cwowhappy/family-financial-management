package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.api.HealthController;
import io.github.cwowhappy.familyfinance.shared.api.RestAccessDeniedHandler;
import io.github.cwowhappy.familyfinance.shared.api.RestAuthenticationEntryPoint;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 接口层的安全配置：默认拒绝。
 *
 * <p>除公开的路径之外，所有接口都要认证。用例层还会再判一次权限，两层是独立的（安全设计 4.2 节）。
 *
 * <p>M0 还没有登录，所以没有会话，接口是无状态的。CSRF 的防护不用 Spring 的令牌，由 {@code SameOriginRequestFilter} 做同源的校验，见安全设计
 * 3.2 节、决策 04。
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

  @Bean
  SecurityFilterChain apiSecurityFilterChain(
      HttpSecurity http,
      RestAuthenticationEntryPoint authenticationEntryPoint,
      RestAccessDeniedHandler accessDeniedHandler,
      // config 不引用基础设施层，过滤器按类型是 Spring 的 OncePerRequestFilter，按名字取（设计 2.4 节）
      @Qualifier("sameOriginRequestFilter") OncePerRequestFilter sameOriginRequestFilter,
      // 接口的 OpenAPI 文档（/v3/api-docs）默认不公开，local 配置下公开（安全设计 4.2 节）
      @Value("${app.api-docs.public:false}") boolean apiDocsPublic)
      throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        // 改状态的请求必须来自本站，这是 CSRF 的防护（安全设计 3.2 节，决策 04）
        .addFilterBefore(sameOriginRequestFilter, UsernamePasswordAuthenticationFilter.class)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> {
          auth.requestMatchers(HealthController.PATH).permitAll();
          // /actuator 只在容器网络里能访问，反向代理不转发它
          auth.requestMatchers("/actuator/health/**").permitAll();
          if (apiDocsPublic) {
            auth.requestMatchers("/v3/api-docs/**").permitAll();
          }
          auth.anyRequest().authenticated();
        })
        .exceptionHandling(exception ->
            exception
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler));
    return http.build();
  }
}
