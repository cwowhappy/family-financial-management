package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.domain.service.PasswordPolicyDomainService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 领域层的装配。
 *
 * <p>应用的时钟截断到微秒，和 PostgreSQL 的 {@code timestamptz} 一致；不截断的话，时间写进数据库再读出来，会和保存时不一致。当前时间一律从这个 {@link
 * Clock} 取（CLAUDE.md）。聚合的标识由应用生成（决策 13），生成器在这里装配，领域层自己不感知 Spring（代码规范 3.3）。
 */
@Configuration(proxyBeanMethods = false)
public class DomainConfig {

  /** 应用里取当前时间的唯一入口。 */
  @Bean
  Clock clock() {
    return truncatedToMicroseconds(Clock.systemUTC());
  }

  /** 标识生成器，时间取自上面注册的时钟。 */
  @Bean
  UuidV7Generator uuidV7Generator(Clock clock) {
    return new UuidV7Generator(clock);
  }

  /** 口令规则的领域服务。领域层不加 Spring 的注解，在这里装配（全局约束的分层一节）。 */
  @Bean
  PasswordPolicyDomainService passwordPolicyDomainService() {
    return new PasswordPolicyDomainService();
  }

  /**
   * 把时钟的精度截断到微秒。
   *
   * <p>不能用 {@link Clock#tick}：它对毫秒以上的时长才有效，时长小于一毫秒时 {@code millis()} 会除以零（JDK 21 的
   * Clock.TickClock）。
   */
  private static Clock truncatedToMicroseconds(Clock baseClock) {
    return new Clock() {
      @Override
      public Instant instant() {
        return baseClock.instant().truncatedTo(ChronoUnit.MICROS);
      }

      @Override
      public ZoneId getZone() {
        return baseClock.getZone();
      }

      @Override
      public Clock withZone(ZoneId zone) {
        return truncatedToMicroseconds(baseClock.withZone(zone));
      }
    };
  }
}
