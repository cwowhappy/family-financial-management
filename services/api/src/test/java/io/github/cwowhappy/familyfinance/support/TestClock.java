package io.github.cwowhappy.familyfinance.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 测试用的、可以拨动的时钟：时间存在静态字段里，{@link #set} 直接拨到某个时刻，{@link #advance} 往前走一段。
 *
 * <p>需要控制时间的集成测试类 {@code @Import(TestClockConfig.class)} 换掉应用里的 {@code Clock} bean，再在测试里拨时间；
 * {@code @AfterEach} 里调 {@link #reset()}，时间不漏到下一个用例。
 *
 * <p>应用正式的时钟（{@code MicrosecondClock}）把时间截断到微秒；这里不用 {@code Clock.tick}——JDK 21 上它对小于一毫秒的时长会让 {@code
 * millis()} 除以零，测试里给的时刻写清楚精度即可。
 */
public final class TestClock extends Clock {

  /** 初始时间：固定的一天，所有用例从它开始。 */
  private static final Instant INITIAL_TIME = Instant.parse("2026-06-01T00:00:00Z");

  private static final AtomicReference<Instant> CURRENT = new AtomicReference<>(INITIAL_TIME);

  private final ZoneId zone;

  /** 构造 UTC 的时钟。 */
  public TestClock() {
    this(ZoneOffset.UTC);
  }

  private TestClock(ZoneId zone) {
    this.zone = zone;
  }

  /** 把时间拨到给定的时刻。 */
  public static void set(Instant instant) {
    CURRENT.set(Objects.requireNonNull(instant, "时刻不能为空"));
  }

  /** 时间往前走给定的一段。 */
  public static void advance(Duration duration) {
    CURRENT.updateAndGet(current -> current.plus(Objects.requireNonNull(duration, "时长不能为空")));
  }

  /** 回到初始时间。每个用例结束后调用（{@code @AfterEach}），时间不漏到下一个用例。 */
  public static void reset() {
    CURRENT.set(INITIAL_TIME);
  }

  @Override
  public Instant instant() {
    return CURRENT.get();
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return new TestClock(Objects.requireNonNull(zone, "时区不能为空"));
  }
}
