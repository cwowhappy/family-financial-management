package io.github.cwowhappy.familyfinance.shared.domain;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

/**
 * UUIDv7 的生成器（RFC 9562）。聚合的标识在构造时由应用生成（决策 13；数据模型 3.5 节）。
 *
 * <p>布局照 RFC 9562：48 位的毫秒时间戳在前，接着 4 位的版本（7）和 12 位的随机数（rand_a），低位是 2 位的变体（10）和 62
 * 位的随机数（rand_b），随机部分一共 74 位。时间从注入的 {@link Clock} 取； 随机数用 {@link
 * SecureRandom}，标识不可预测（SEC-R02）。实例线程安全。
 */
public final class UuidV7Generator {

  /** 版本字段的值：7（0111），写在时间戳后面的 4 位里。 */
  private static final long VERSION_7 = 0x7000L;

  /** 变体字段的值：10（最高位 1、第二位 0，RFC 9562），写在低 64 位的最高两位上。 */
  private static final long RFC_VARIANT = 0x8000000000000000L;

  /** 时间戳的低 48 位掩码。 */
  private static final long TIMESTAMP_MASK = 0xFFFFFFFFFFFFL;

  /** rand_a 的 12 位掩码。 */
  private static final long RAND_A_MASK = 0xFFFL;

  /** rand_b 的 62 位掩码。 */
  private static final long RAND_B_MASK = 0x3FFFFFFFFFFFFFFFL;

  private final Clock clock;

  private final SecureRandom random;

  /** 用给定的时钟构造。 */
  public UuidV7Generator(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    this.random = new SecureRandom();
  }

  /** 生成一个新的 UUIDv7。 */
  public UUID next() {
    long timestamp = (clock.millis() & TIMESTAMP_MASK) << 16;
    long randA = random.nextLong() & RAND_A_MASK;
    long randB = random.nextLong() & RAND_B_MASK;
    return new UUID(timestamp | VERSION_7 | randA, RFC_VARIANT | randB);
  }
}
