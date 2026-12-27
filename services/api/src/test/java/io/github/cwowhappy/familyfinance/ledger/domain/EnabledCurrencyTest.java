package io.github.cwowhappy.familyfinance.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 账本启用的币种（账本聚合的从表）：时间由聚合在接入时传入，不由回调取（全局约束的“时间”一条）。 */
class EnabledCurrencyTest {

  /** 账本创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  /** 启用币种（接入聚合）的时刻。 */
  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  @Test
  @DisplayName("接进聚合时把创建时间和修改时间都写成传入的时刻")
  void attachToWritesTimestampsFromTheGivenInstant() {
    Ledger ledger =
        Ledger.createPersonal(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), T0);
    EnabledCurrency currency = new EnabledCurrency(UUID.randomUUID(), "USD");

    currency.attachTo(ledger, T1);

    assertThat(currency.getCurrencyCode()).isEqualTo("USD");
    assertThat(currency.getCreatedAt()).isEqualTo(T1);
    assertThat(currency.getUpdatedAt()).isEqualTo(T1);
  }
}
