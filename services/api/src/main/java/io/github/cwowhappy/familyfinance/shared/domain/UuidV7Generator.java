package io.github.cwowhappy.familyfinance.shared.domain;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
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

  /** 随机数：共享一份（{@code SecureRandom} 线程安全），实例和静态的生成走同一个源。 */
  private static final SecureRandom RANDOM = new SecureRandom();

  private final Clock clock;

  /** 用给定的时钟构造。 */
  public UuidV7Generator(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "时钟不能为空");
  }

  /** 生成一个新的 UUIDv7。 */
  public UUID next() {
    return next(Instant.ofEpochMilli(clock.millis()));
  }

  /**
   * 用给定的时刻生成一个新的 UUIDv7：聚合的工厂方法造内部的实体时用（成员关系、邀请的标识不在方法的签名里， 由聚合用调用方传入的时刻生成，标识的格式和由应用生成的要求不变）。
   *
   * @param now 生成标识的时刻，取它的时间戳部分
   */
  public static UUID next(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    long timestamp = (now.toEpochMilli() & TIMESTAMP_MASK) << 16;
    long randA = RANDOM.nextLong() & RAND_A_MASK;
    long randB = RANDOM.nextLong() & RAND_B_MASK;
    return new UUID(timestamp | VERSION_7 | randA, RFC_VARIANT | randB);
  }
}
