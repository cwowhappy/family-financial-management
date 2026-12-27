package io.github.cwowhappy.familyfinance.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 用户当前选中的账本：时间由调用方传入，不由回调取（全局约束的“时间”一条）。 */
class LedgerSelectionTest {

  /** 第一次选择的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  /** 改选时的时刻。 */
  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  @Test
  @DisplayName("第一次选择把创建时间和修改时间都写成传入的 now")
  void ofWritesTimestampsFromNow() {
    UUID userId = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();

    LedgerSelection selection = LedgerSelection.of(UUID.randomUUID(), userId, ledgerId, T0);

    assertThat(selection.getUserId()).isEqualTo(userId);
    assertThat(selection.getLedgerId()).isEqualTo(ledgerId);
    assertThat(selection.getCreatedAt()).isEqualTo(T0);
    assertThat(selection.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("改选另一个账本把修改时间更新成传入的 now，创建时间不变")
  void pointToUpdatesUpdatedAt() {
    LedgerSelection selection =
        LedgerSelection.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), T0);
    UUID otherLedgerId = UUID.randomUUID();

    selection.pointTo(otherLedgerId, T1);

    assertThat(selection.getLedgerId()).isEqualTo(otherLedgerId);
    assertThat(selection.getCreatedAt()).isEqualTo(T0);
    assertThat(selection.getUpdatedAt()).isEqualTo(T1);
  }
}
