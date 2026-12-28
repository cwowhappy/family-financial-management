package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.AccountBalanceDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.TransactionPolicyDomainService;
import io.github.cwowhappy.familyfinance.family.domain.service.InvitationCodeGenerator;
import io.github.cwowhappy.familyfinance.ledger.domain.service.PermissionMatrixDomainService;
import io.github.cwowhappy.familyfinance.shared.domain.MicrosecondClock;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 领域层的装配。
 *
 * <p>应用的时钟截断到微秒（{@link MicrosecondClock}），和 PostgreSQL 的 {@code timestamptz} 一致；不截断的话，时间写进数据库再读出来，
 * 会和保存时不一致。当前时间一律从这个 {@link Clock} 取（CLAUDE.md）。聚合的标识由应用生成（决策 13），生成器在这里装配，领域层自己不感知 Spring（代码规范
 * 3.3）。
 */
@Configuration(proxyBeanMethods = false)
public class DomainConfig {

  /** 应用里取当前时间的唯一入口。 */
  @Bean
  Clock clock() {
    return new MicrosecondClock(Clock.systemUTC());
  }

  /** 标识生成器，时间取自上面注册的时钟。 */
  @Bean
  UuidV7Generator uuidV7Generator(Clock clock) {
    return new UuidV7Generator(clock);
  }

  /** 邀请码的生成器（决策 12：SecureRandom 逐位取）。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  InvitationCodeGenerator invitationCodeGenerator() {
    return new InvitationCodeGenerator();
  }

  /** 口令规则的领域服务。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  PasswordPolicyDomainService passwordPolicyDomainService() {
    return new PasswordPolicyDomainService();
  }

  /** 账本权限矩阵的领域服务（GR-05）。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  PermissionMatrixDomainService permissionMatrixDomainService() {
    return new PermissionMatrixDomainService();
  }

  /** 交易跨聚合检查的领域服务（设计 1.3 节）。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  TransactionPolicyDomainService transactionPolicyDomainService() {
    return new TransactionPolicyDomainService();
  }

  /** 余额和信用卡额度计算的领域服务（设计 1.2 节）。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  AccountBalanceDomainService accountBalanceDomainService() {
    return new AccountBalanceDomainService();
  }

  /** 分类跨聚合规则的领域服务（设计 1.2 节）。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  CategoryPolicyDomainService categoryPolicyDomainService() {
    return new CategoryPolicyDomainService();
  }
}
