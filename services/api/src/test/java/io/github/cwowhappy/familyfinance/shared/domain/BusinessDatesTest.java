package io.github.cwowhappy.familyfinance.shared.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 业务时区的“今天”（GR-26）：按 Asia/Shanghai 算，UTC 的 16 点是上海的零点。见 test-cases/记账.md 的 TXN-U12。 */
class BusinessDatesTest {

  @Test
  @DisplayName("UTC 15:59 时上海还是同一天")
  void todayBeforeUtcSixteenIsSameDay() {
    // GR-26：2026-12-27T15:59Z 在上海是 12-27 23:59，今天还是 12-27
    Clock clock = Clock.fixed(Instant.parse("2026-12-27T15:59:00Z"), ZoneOffset.UTC);

    assertThat(BusinessDates.today(clock)).isEqualTo(LocalDate.of(2026, 12, 27));
  }

  @Test
  @DisplayName("UTC 16:00 起上海已是第二天")
  void todayFromUtcSixteenIsNextDay() {
    // GR-26：2026-12-27T16:00Z 在上海是 12-28 00:00，今天已经是 12-28
    Clock clock = Clock.fixed(Instant.parse("2026-12-27T16:00:00Z"), ZoneOffset.UTC);

    assertThat(BusinessDates.today(clock)).isEqualTo(LocalDate.of(2026, 12, 28));
  }
}
