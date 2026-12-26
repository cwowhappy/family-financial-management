package io.github.cwowhappy.familyfinance.shared.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 截断到微秒的时钟。Task 1 里 {@code Clock.tick} 的缺陷（时长小于一毫秒时 {@code millis()} 除以零）就是在这里补上测试的。 */
class MicrosecondClockTest {

  /** 带纳秒的时刻：截断后应该丢掉第 7 位往后的数字。 */
  private static final Instant WITH_NANOS = Instant.parse("2026-01-01T00:00:00.123456789Z");

  /** 同一时刻截断到微秒。 */
  private static final Instant WITH_MICROS = Instant.parse("2026-01-01T00:00:00.123456Z");

  @Test
  @DisplayName("millis() 不抛异常，和 instant() 的毫秒值一致")
  void millisDoesNotThrowAndMatchesInstant() {
    // Clock.tick 对小于一毫秒的时长在这里除以零；截断到微秒的时钟必须能正常走
    Clock clock = new MicrosecondClock(Clock.fixed(WITH_NANOS, ZoneOffset.UTC));

    assertThat(clock.millis())
        .isEqualTo(clock.instant().toEpochMilli())
        .isEqualTo(1_767_225_600_123L);
  }

  @Test
  @DisplayName("instant() 截断到微秒")
  void instantIsTruncatedToMicros() {
    Clock clock = new MicrosecondClock(Clock.fixed(WITH_NANOS, ZoneOffset.UTC));

    assertThat(clock.instant()).isEqualTo(WITH_MICROS);
  }

  @Test
  @DisplayName("withZone() 换时区，截断的精度不变")
  void withZoneKeepsTruncation() {
    Clock clock = new MicrosecondClock(Clock.fixed(WITH_NANOS, ZoneOffset.UTC));
    ZoneId tokyo = ZoneId.of("Asia/Tokyo");

    Clock inTokyo = clock.withZone(tokyo);

    assertThat(inTokyo.getZone()).isEqualTo(tokyo);
    assertThat(inTokyo.instant()).isEqualTo(WITH_MICROS);
  }

  @Test
  @DisplayName("getZone() 委托给基础时钟")
  void getZoneDelegatesToBaseClock() {
    ZoneId shanghai = ZoneId.of("Asia/Shanghai");
    Clock clock = new MicrosecondClock(Clock.fixed(Instant.EPOCH, shanghai));

    assertThat(clock.getZone()).isEqualTo(shanghai);
  }

  @Test
  @DisplayName("相等性看基础时钟；toString 说明类和基础时钟")
  void equalsByBaseClockAndToString() {
    Clock fixed = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    MicrosecondClock clock = new MicrosecondClock(fixed);

    assertThat(clock.equals(clock)).isTrue();
    assertThat(clock)
        .isEqualTo(new MicrosecondClock(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)))
        .hasSameHashCodeAs(new MicrosecondClock(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)))
        .isNotEqualTo(new MicrosecondClock(Clock.fixed(Instant.EPOCH, ZoneId.of("Asia/Tokyo"))))
        .isNotEqualTo(fixed)
        .hasToString("MicrosecondClock[" + fixed + "]");
  }

  @Test
  @DisplayName("基础时钟不能为空")
  void rejectsNullBaseClock() {
    assertThatNullPointerException().isThrownBy(() -> new MicrosecondClock(null));
  }
}
