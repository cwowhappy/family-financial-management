package io.github.cwowhappy.familyfinance.shared.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UUIDv7 的生成器。用例是 ACC-U13（决策 13；数据模型 3.5 节），见 test-cases/账号安全.md。 */
class UuidV7GeneratorTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  @DisplayName("生成的标识是版本 7、RFC 的变体")
  void generatesVersion7WithRfcVariant() {
    // ACC-U13
    UuidV7Generator generator = new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC));
    for (int i = 0; i < 1000; i++) {
      UUID uuid = generator.next();
      assertThat(uuid.version()).isEqualTo(7);
      assertThat(uuid.variant()).isEqualTo(2);
    }
  }

  @Test
  @DisplayName("时钟往前拨，标识不减")
  void doesNotGoBackwardsWithTime() {
    // ACC-U13
    MovableClock clock = new MovableClock(T0);
    UuidV7Generator generator = new UuidV7Generator(clock);
    UUID first = generator.next();
    clock.moveTo(T0.plusSeconds(1));
    UUID second = generator.next();
    assertThat(compareUnsigned(second, first)).isPositive();
  }

  @Test
  @DisplayName("同一个毫秒里生成的互不相同")
  void isUniqueWithinOneMillisecond() {
    // ACC-U13
    UuidV7Generator generator = new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC));
    Set<UUID> generated = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      generated.add(generator.next());
    }
    assertThat(generated).hasSize(1000);
  }

  /** 按 RFC 9562 的顺序做无符号比较：先比高 64 位，再比低 64 位。 */
  private static int compareUnsigned(UUID left, UUID right) {
    int byMostSignificant =
        Long.compareUnsigned(left.getMostSignificantBits(), right.getMostSignificantBits());
    if (byMostSignificant != 0) {
      return byMostSignificant;
    }
    return Long.compareUnsigned(left.getLeastSignificantBits(), right.getLeastSignificantBits());
  }

  /** 可以拨动的时钟：测试里用它把时间往前拨。 */
  private static final class MovableClock extends Clock {

    private Instant now;

    MovableClock(Instant now) {
      this.now = now;
    }

    void moveTo(Instant now) {
      this.now = now;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      throw new UnsupportedOperationException("测试用的时钟不支持换时区");
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
