package io.github.cwowhappy.familyfinance.shared.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 截断到微秒的时钟：包裹一个基础时钟，把它的当前时间按纪元对齐截断到微秒。
 *
 * <p>数据库的时间戳只存到微秒（PostgreSQL 的 {@code timestamptz}），而 Linux 上的系统时钟精确到纳秒。不截断的话，时间写进数据库再读出来，
 * 会和保存时不一致（CLAUDE.md）。应用里取当前时间的时钟用它（config/DomainConfig）：聚合里不存时钟，时间由调用方传进工厂和修改方法（设计 1.2 节）。
 *
 * <p>不能用 {@link Clock#tick}：它对毫秒以上的时长才有效，时长小于一毫秒时 {@code millis()} 会除以零（JDK 21 的 Clock.TickClock）。
 * 这个类自己截断，{@code millis()} 走 {@link Clock} 的默认实现，从截断后的 {@link #instant()} 推出，两条路的结果一致。
 *
 * <p>实例不可变，线程安全；相等性看基础时钟。
 */
public final class MicrosecondClock extends Clock {

  private final Clock baseClock;

  /** 包裹给定的基础时钟。 */
  public MicrosecondClock(Clock baseClock) {
    this.baseClock = Objects.requireNonNull(baseClock, "基础时钟不能为空");
  }

  /** 当前时间：基础时钟的时间按纪元对齐截断到微秒。 */
  @Override
  public Instant instant() {
    return baseClock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /** 基础时钟的时区。 */
  @Override
  public ZoneId getZone() {
    return baseClock.getZone();
  }

  /** 换一个时区的视图，截断的精度不变。 */
  @Override
  public Clock withZone(ZoneId zone) {
    return new MicrosecondClock(baseClock.withZone(zone));
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    return obj instanceof MicrosecondClock other && baseClock.equals(other.baseClock);
  }

  @Override
  public int hashCode() {
    return baseClock.hashCode();
  }

  @Override
  public String toString() {
    return "MicrosecondClock[" + baseClock + "]";
  }
}
