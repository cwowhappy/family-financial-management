package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 账本时区的“今天”已经挪到 {@link BusinessDates}（F-004 决策 15），这里验证转发和它算出来的结果一致。 */
class LedgerDatesTest {

  @Test
  @DisplayName("转发到 BusinessDates：上海零点前后两种时刻的结果都一致")
  void forwardingMatchesBusinessDates() {
    // GR-26：UTC 的 16 点是上海的零点，转发前后的“今天”应该是同一天
    Clock beforeUtcSixteen = Clock.fixed(Instant.parse("2026-12-27T15:59:00Z"), ZoneOffset.UTC);
    Clock fromUtcSixteen = Clock.fixed(Instant.parse("2026-12-27T16:00:00Z"), ZoneOffset.UTC);

    assertThat(LedgerDates.today(beforeUtcSixteen))
        .isEqualTo(BusinessDates.today(beforeUtcSixteen));
    assertThat(LedgerDates.today(fromUtcSixteen)).isEqualTo(BusinessDates.today(fromUtcSixteen));
  }
}
