package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.api.PasswordResetController;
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
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 接口层的安全配置：默认拒绝。
 *
 * <p>除公开的路径之外，所有接口都要认证；用例层还会再判一次权限，两层是独立的（安全设计 4.2 节）。
 *
 * <p>认证靠会话的 Cookie，由 {@code SessionAuthenticationFilter} 完成，不用 HttpSession，会话管理仍是 STATELESS（决策
 * 01）。CSRF 的防护不用 Spring 的令牌，由 {@code SameOriginRequestFilter} 做同源的校验， 见安全设计 3.2 节、决策 04。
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
      @Qualifier("sessionAuthenticationFilter") OncePerRequestFilter sessionAuthenticationFilter,
      @Qualifier("passwordChangeRequiredFilter") OncePerRequestFilter passwordChangeRequiredFilter,
      @Qualifier("rateLimitFilter") OncePerRequestFilter rateLimitFilter,
      // F-006 决策 10 的按用户限流（设计 5.6 节）：键是用户标识，必须排在会话认证之后
      @Qualifier("accountActionRateLimitFilter") OncePerRequestFilter accountActionRateLimitFilter,
      // 接口的 OpenAPI 文档（/v3/api-docs）默认不公开，local 配置下公开（安全设计 4.2 节）
      @Value("${app.api-docs.public:false}") boolean apiDocsPublic)
      throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        // 过滤链的顺序照设计 2.4 节：限流、同源的检查、会话认证、必须先改密码的拦截。
        // 限流排最前面：锚在 AbstractPreAuthenticatedProcessingFilter 之前——它在 Spring Security 的默认次序里
        // 严格排在 UsernamePasswordAuthenticationFilter 之前（中间隔着 CAS、OAuth2、SAML 的过滤器，每级差 100），
        // 限流的序号因此严格更小，不依赖同序时的稳定排序，也不用在这里引用项目里的过滤器类。
        // 其余三个都排在 UsernamePasswordAuthenticationFilter 之前，顺序相同时按加入的先后排，按这个顺序调用
        .addFilterBefore(rateLimitFilter, AbstractPreAuthenticatedProcessingFilter.class)
        .addFilterBefore(sameOriginRequestFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(sessionAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
        // 账号操作的按用户限流（F-006 决策 10）：排在会话认证之后、必须先改密码之前——认证之后先限流，
        // 处在“必须先改密码”状态的用户刷账号安全的接口也照常计数，超限先见 429、再看 403（设计 5.6 节）
        .addFilterBefore(accountActionRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(passwordChangeRequiredFilter, UsernamePasswordAuthenticationFilter.class)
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
          // 注册、登录和退出登录是公开的（设计 2.1 节）；微信授权的回调也是——绑定动作在 state 行上、不靠会话
          // （设计 2.6 节），浏览器从微信跳回来的 GET；找回密码的两条也是（F-006 设计 2.1 节，防枚举的次序在
          // PasswordResetService）——放行清单的常量挂在控制器上
          auth.requestMatchers(
                  "/api/v1/auth/register",
                  "/api/v1/auth/login",
                  "/api/v1/auth/logout",
                  AccountSecurityController.PATH_WECHAT_CALLBACK,
                  PasswordResetController.PATH_CODE,
                  PasswordResetController.PATH_RESET)
              .permitAll();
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
