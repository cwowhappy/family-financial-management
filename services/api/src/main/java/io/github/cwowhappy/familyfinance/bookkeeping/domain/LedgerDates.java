package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 账本的时区（GR-26）和按它算的“今天”。
 *
 * <p>业务日期的“今天”按账本的时区 {@link #ZONE} 算：UTC 的 16 点是上海的零点，出差时不会记错天。 写在一个地方（全局约束的“时间”一条），
 * TransactionPolicyDomainService 和应用服务都用 {@link #today(Clock)}， 时钟由调用方传入，别处不要各算各的。
 */
public final class LedgerDates {

  /** 账本的时区（GR-26）：整个应用里所有账本都用它算业务日期。 */
  public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

  private LedgerDates() {}

  /** 账本时区的“今天”：时钟照传入的取，时区换成账本的。 */
  public static LocalDate today(Clock clock) {
    return LocalDate.now(clock.withZone(ZONE));
  }
}
