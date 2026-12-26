package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.cwowhappy.familyfinance.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 进程内的固定窗口限流器（ACC-I22 到 ACC-I24 的规则，设计 5.2 节）：窗口从某个地址的第一次请求起算 60 秒，窗口内超过上限就拒绝，过了窗口重新计数；
 * 地址互相独立；表满了淘汰最久没用的键。
 */
class InProcessRateLimiterTest {

  /** 用例里的 T0，和 {@link TestClock} 的初始时间一致。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final int LIMIT = 5;

  private static final Duration WINDOW = Duration.ofSeconds(60);

  private final InProcessRateLimiter limiter =
      new InProcessRateLimiter(
          LIMIT, WINDOW, new TestClock(), InProcessRateLimiter.MAX_TRACKED_ADDRESSES);

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("窗口内到上限为止都放行，超出的拒绝；Retry-After 向上取整到秒、至少 1 秒")
  void allowsUpToLimitPerWindow() {
    // ACC-I22 的规则：上限内的请求都放行
    for (int i = 0; i < LIMIT; i++) {
      assertThat(limiter.tryAcquire("203.0.113.10")).isTrue();
    }
    // 超出上限：拒绝，窗口从第一次请求起算还剩整 60 秒
    assertThat(limiter.tryAcquire("203.0.113.10")).isFalse();
    assertThat(limiter.retryAfter("203.0.113.10")).isEqualTo(Duration.ofSeconds(60));
    // 剩余不足 1 秒时向上取整到 1 秒
    TestClock.advance(Duration.ofSeconds(59).plusMillis(600));
    assertThat(limiter.retryAfter("203.0.113.10")).isEqualTo(Duration.ofSeconds(1));
  }

  @Test
  @DisplayName("窗口从第一次请求起算，过了窗口重新计数")
  void windowStartsAtFirstRequest() {
    // ACC-I24 的规则：窗口从第一次请求起算
    assertThat(limiter.tryAcquire("203.0.113.10")).isTrue();
    // 第 59 秒还在同一个窗口里：还剩 4 个名额，第 6 次拒绝
    TestClock.advance(Duration.ofSeconds(59));
    for (int i = 0; i < LIMIT - 1; i++) {
      assertThat(limiter.tryAcquire("203.0.113.10")).isTrue();
    }
    assertThat(limiter.tryAcquire("203.0.113.10")).isFalse();
    // 第一次请求在 T0，拨到它的 61 秒后：窗口过期，重新放行
    TestClock.set(T0.plus(Duration.ofSeconds(61)));
    assertThat(limiter.tryAcquire("203.0.113.10")).isTrue();
    // 新的窗口从这一刻起算，重新计数：还剩 4 个名额，第 6 次拒绝
    for (int i = 0; i < LIMIT - 1; i++) {
      assertThat(limiter.tryAcquire("203.0.113.10")).isTrue();
    }
    assertThat(limiter.tryAcquire("203.0.113.10")).isFalse();
  }

  @Test
  @DisplayName("地址互相独立：一个地址超限不影响另一个地址")
  void addressesAreIndependent() {
    // ACC-I23 的规则：一个地址超限后，另一个地址不受影响
    for (int i = 0; i <= LIMIT; i++) {
      assertThat(limiter.tryAcquire("203.0.113.10")).isEqualTo(i < LIMIT);
    }
    assertThat(limiter.tryAcquire("203.0.113.11")).isTrue();
  }

  @Test
  @DisplayName("窗口的上限或表的容量小于 1：构造时抛异常，写明是哪个参数")
  void rejectsLimitsBelowOne() {
    // 阈值配成 0 时绑定不报错、限流静默失效，公共构造器对自己负责
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new InProcessRateLimiter(
                0, WINDOW, new TestClock(), InProcessRateLimiter.MAX_TRACKED_ADDRESSES))
        .withMessageContaining("maxPerWindow 不能小于 1：0");
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new InProcessRateLimiter(
                -3, WINDOW, new TestClock(), InProcessRateLimiter.MAX_TRACKED_ADDRESSES))
        .withMessageContaining("maxPerWindow 不能小于 1：-3");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new InProcessRateLimiter(LIMIT, WINDOW, new TestClock(), 0))
        .withMessageContaining("maxKeys 不能小于 1：0");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new InProcessRateLimiter(LIMIT, WINDOW, new TestClock(), -7))
        .withMessageContaining("maxKeys 不能小于 1：-7");
  }

  @Test
  @DisplayName("键满了淘汰最久没用的：被淘汰的地址重新计数，没被淘汰的窗口保持")
  void evictsLeastRecentlyUsedKeysWhenFull() {
    InProcessRateLimiter small = new InProcessRateLimiter(LIMIT, WINDOW, new TestClock(), 3);
    // 三个地址都用起来：A 用了 4 次，B 用满 5 次，C 来了 1 次；再摸一下 A，B 变成最久没用的
    acquire(small, "203.0.113.1", 4);
    acquire(small, "203.0.113.2", LIMIT);
    acquire(small, "203.0.113.3", 1);
    assertThat(small.tryAcquire("203.0.113.1")).isTrue();
    // 第 4 个地址进来：表满了，淘汰最久没用的 B
    assertThat(small.tryAcquire("203.0.113.4")).isTrue();
    // B 被淘汰：下一次请求是新的窗口（若还在，这是原来窗口里的第 6 次，本该拒绝）
    assertThat(small.tryAcquire("203.0.113.2")).isTrue();
    // A 没被淘汰：还是原来的窗口，第 6 次拒绝
    assertThat(small.tryAcquire("203.0.113.1")).isFalse();
  }

  /** 对一个地址连续请求给定的次数，断言每一次都放行。 */
  private static void acquire(InProcessRateLimiter limiter, String address, int times) {
    for (int i = 0; i < times; i++) {
      assertThat(limiter.tryAcquire(address)).isTrue();
    }
  }
}
