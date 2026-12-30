package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.application.RetentionProperties;
import io.github.cwowhappy.familyfinance.account.domain.LoginFailureGateway;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit.AccountActionRateLimitFilter;
import io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit.InProcessRateLimiter;
import io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit.RateLimitFilter;
import io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit.RateLimitProperties;
import io.github.cwowhappy.familyfinance.account.infrastructure.security.Argon2PasswordHashAdapter;
import io.github.cwowhappy.familyfinance.account.infrastructure.security.InProcessLoginFailureAdapter;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * account 模块的技术装配：口令散列的参数（设计 1.7 节）、登录失败的计数（设计 1.2 节）、 注册、登录和邀请的限流（设计 2.4 节第 1 个）以及审计日志、会话的保留期限（设计
 * 5.2 节）。
 *
 * <p>Argon2id 的参数放在配置里（{@code app.security.password.argon2}，设计 5.6 节），环境之间可以不同：本机开发和测试环境用正式的值，
 * 测试的配置换成很小的值，用例才不会每个都多等几百毫秒。限流的阈值同理（{@code app.security.rate-limit}，设计 5.2 节）。
 * 网关的实现在基础设施层、装配在这里（全局约束的分层一节），领域层不感知 Spring。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({RateLimitProperties.class, RetentionProperties.class})
public class AccountConfig {

  /** 限流的固定窗口：从每个地址的第一次请求起算 60 秒（设计 5.2 节）。 */
  private static final Duration RATE_LIMIT_WINDOW = Duration.ofSeconds(60);

  /** 口令散列的端口，实现在基础设施层（T-20）。 */
  @Bean
  PasswordHashGateway passwordHashGateway(
      @Value("${app.security.password.argon2.salt-length}") int saltLength,
      @Value("${app.security.password.argon2.hash-length}") int hashLength,
      @Value("${app.security.password.argon2.parallelism}") int parallelism,
      @Value("${app.security.password.argon2.memory}") int memory,
      @Value("${app.security.password.argon2.iterations}") int iterations) {
    return new Argon2PasswordHashAdapter(saltLength, hashLength, parallelism, memory, iterations);
  }

  /** 登录失败计数的端口，实现在基础设施层（决策 02）。进程内有状态，整个应用共用一个。 */
  @Bean
  LoginFailureGateway loginFailureGateway() {
    return new InProcessLoginFailureAdapter();
  }

  /** 登录的限流器（设计 5.2 节）：同一个地址每分钟 {@code app.security.rate-limit.login-per-minute} 次。 */
  @Bean
  InProcessRateLimiter loginRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.loginPerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /** 注册的限流器（设计 5.2 节）：同一个地址每分钟 {@code app.security.rate-limit.register-per-minute} 次。 */
  @Bean
  InProcessRateLimiter registerRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.registerPerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /** 查看和接受邀请共用的限流器（设计 5.2 节，决策 13）：同一个地址每分钟 {@code app.security.rate-limit.join-per-minute} 次。 */
  @Bean
  InProcessRateLimiter joinRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.joinPerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /**
   * 账号安全写操作共用的限流器（F-006 决策 10，设计 5.6 节）：绑定、解绑、发码五条路径共用， 每个用户每分钟 {@code
   * app.security.rate-limit.account-action-per-minute} 次。键是用户的标识，由 {@link
   * AccountActionRateLimitFilter} 从认证结果里取。
   */
  @Bean
  InProcessRateLimiter accountActionRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.accountActionPerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /**
   * 找回发码的限流器（F-006 设计 5.6 节）：同一个客户端地址每分钟 {@code
   * app.security.rate-limit.password-reset-code-per-minute} 次。
   */
  @Bean
  InProcessRateLimiter passwordResetCodeRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.passwordResetCodePerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /**
   * 找回提交的限流器（F-006 设计 5.6 节）：同一个客户端地址每分钟 {@code
   * app.security.rate-limit.password-reset-submit-per-minute} 次。和发码的各一个实例、不共用。
   */
  @Bean
  InProcessRateLimiter passwordResetSubmitRateLimiter(RateLimitProperties properties, Clock clock) {
    return new InProcessRateLimiter(
        properties.passwordResetSubmitPerMinute(),
        RATE_LIMIT_WINDOW,
        clock,
        InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
  }

  /**
   * 限流的过滤器，装配进 {@code SecurityConfig} 的安全过滤链（排最前面）。当前时间取应用的 {@link Clock} （截断到微秒），测试里用 {@code
   * TestClock} 换掉它。
   */
  @Bean
  OncePerRequestFilter rateLimitFilter(
      @Qualifier("loginRateLimiter") InProcessRateLimiter loginLimiter,
      @Qualifier("registerRateLimiter") InProcessRateLimiter registerLimiter,
      @Qualifier("joinRateLimiter") InProcessRateLimiter joinLimiter,
      @Qualifier("passwordResetCodeRateLimiter") InProcessRateLimiter passwordResetCodeLimiter,
      @Qualifier("passwordResetSubmitRateLimiter") InProcessRateLimiter passwordResetSubmitLimiter,
      RestApiErrorWriter errorWriter) {
    return new RateLimitFilter(
        loginLimiter,
        registerLimiter,
        joinLimiter,
        passwordResetCodeLimiter,
        passwordResetSubmitLimiter,
        errorWriter);
  }

  /**
   * 账号操作的限流过滤器（F-006 决策 10，设计 5.6 节），装配进 {@code SecurityConfig} 的安全过滤链：
   * 排在会话认证之后、“必须先改密码”之前——它按用户计，必须在认证之后才能拿到键；认证之后先限流， 处在“必须先改密码”状态的用户刷这些接口也照常计数、超限先见 429。
   */
  @Bean
  OncePerRequestFilter accountActionRateLimitFilter(
      @Qualifier("accountActionRateLimiter") InProcessRateLimiter accountActionLimiter,
      RestApiErrorWriter errorWriter) {
    return new AccountActionRateLimitFilter(accountActionLimiter, errorWriter);
  }
}
