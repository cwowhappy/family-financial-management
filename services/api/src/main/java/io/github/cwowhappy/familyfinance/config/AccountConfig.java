package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.domain.LoginFailureGateway;
import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.infrastructure.security.Argon2PasswordHashAdapter;
import io.github.cwowhappy.familyfinance.account.infrastructure.security.InProcessLoginFailureAdapter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * account 模块的技术装配：口令散列的参数（设计 1.7 节）和登录失败的计数（设计 1.2 节）。
 *
 * <p>Argon2id 的参数放在配置里（{@code app.security.password.argon2}，设计 5.6 节），环境之间可以不同：本机开发和测试环境用正式的值，
 * 测试的配置换成很小的值，用例才不会每个都多等几百毫秒。网关的实现在基础设施层、装配在这里（全局约束的分层一节），领域层不感知 Spring。
 */
@Configuration(proxyBeanMethods = false)
public class AccountConfig {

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
}
