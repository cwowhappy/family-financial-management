package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.github.cwowhappy.familyfinance.account.domain.User;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 进程内的登录失败计数表。用例是 ACC-U17、ACC-U18（FS-ACC-01 异常第 5 条、决策 02），见 test-cases/账号安全.md。
 *
 * <p>规则和 {@code User} 的相同：连续失败到第 5 次锁定 15 分钟，锁定期里的失败不延长。
 */
class InProcessLoginFailureAdapterTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  private final InProcessLoginFailureAdapter adapter = new InProcessLoginFailureAdapter();

  @Test
  @DisplayName("对不存在的用户名连续记 5 次失败：第 5 次锁定，15 分钟后解锁")
  void locksUnknownUsernameAfterFiveFailures() {
    // ACC-U17（FS-ACC-01 异常第 5 条；决策 02）
    for (int i = 0; i < 4; i++) {
      adapter.recordFailure("ghost", T0);
    }
    assertThat(adapter.isLocked("ghost", T0)).isFalse();

    adapter.recordFailure("ghost", T0); // 第 5 次：锁定
    assertThat(adapter.isLocked("ghost", T0)).isTrue();
    assertThat(adapter.isLocked("ghost", T0.plusSeconds(1))).isTrue();
    assertThat(adapter.isLocked("ghost", T0.plus(User.LOCK_DURATION))).isFalse();
    // 锁定的剩余时长：没锁定时是零，锁定期里是到解锁的时长，过了也是零
    assertThat(adapter.remainingLock("ghost", T0)).isEqualTo(User.LOCK_DURATION);
    assertThat(adapter.remainingLock("ghost", T0.plusSeconds(30)))
        .isEqualTo(User.LOCK_DURATION.minusSeconds(30));
    assertThat(adapter.remainingLock("ghost", T0.plus(User.LOCK_DURATION)))
        .isEqualTo(Duration.ZERO);
    assertThat(adapter.remainingLock("没人记过", T0)).isEqualTo(Duration.ZERO);
  }

  @Test
  @DisplayName("一个用户名的计数不影响另一个用户名")
  void oneUsernameDoesNotAffectAnother() {
    // ACC-U17（决策 02）：计数按用户名隔离
    for (int i = 0; i < 5; i++) {
      adapter.recordFailure("ghost", T0);
    }
    for (int i = 0; i < 3; i++) {
      adapter.recordFailure("phantom", T0);
    }

    assertThat(adapter.isLocked("phantom", T0)).isFalse();
    assertThat(adapter.isLocked("ghost", T0)).isTrue();
  }

  @Test
  @DisplayName("表满 1 万个用户名后淘汰最早写入的，不抛异常")
  void evictsOldestWhenTableIsFull() {
    // ACC-U18（决策 02）：上限 1 万个用户名，满了淘汰最早写入的；每个用户名都记满 5 次失败，断言才有区别
    assertThatCode(
            () -> {
              for (int i = 1; i <= 10001; i++) {
                for (int j = 0; j < User.MAX_FAILED_ATTEMPTS; j++) {
                  adapter.recordFailure("ghost-" + i, T0);
                }
              }
            })
        .doesNotThrowAnyException();

    assertThat(adapter.isLocked("ghost-1", T0)).isFalse(); // 第 1 个被淘汰了
    assertThat(adapter.isLocked("ghost-10001", T0)).isTrue(); // 第 10001 个还在
  }

  @Test
  @DisplayName("锁过期后再失败重新锁定：新的锁定期里的失败照旧不延长（ACC-I20 沿用，分支评审补充）")
  void rearmsLockWhenFailureHappensAfterLockExpired() {
    // ACC-I20（FS-ACC-01 异常第 5 条，整条分支评审补充）：不存在的用户名的计数表和 {@code User} 的聚合是同一条规则，
    // 锁过期后的第一次失败要重新锁定，不然熬过第一个锁定期之后锁定就失效了
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      adapter.recordFailure("ghost", T0);
    }
    Instant lockEnd = T0.plus(User.LOCK_DURATION);
    assertThat(adapter.isLocked("ghost", lockEnd)).isFalse();

    adapter.recordFailure("ghost", lockEnd); // 锁过期后的第一次失败：重新锁定

    assertThat(adapter.remainingLock("ghost", lockEnd)).isEqualTo(User.LOCK_DURATION);
    assertThat(adapter.isLocked("ghost", lockEnd.plus(User.LOCK_DURATION))).isFalse();

    // 新的锁定期里的失败照旧不延长
    adapter.recordFailure("ghost", lockEnd.plusSeconds(30));
    assertThat(adapter.remainingLock("ghost", lockEnd.plusSeconds(30)))
        .isEqualTo(User.LOCK_DURATION.minusSeconds(30));
  }
}
