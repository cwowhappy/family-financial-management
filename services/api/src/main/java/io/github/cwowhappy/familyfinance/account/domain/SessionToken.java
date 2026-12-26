package io.github.cwowhappy.familyfinance.account.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * 会话令牌的值对象：不透明的令牌值（进 Cookie 的那个）和它的 SHA-256 散列值（进数据库的那个）。
 *
 * <p>令牌是 32 字节的安全随机数（安全设计 3.1 第 1 条），值编码成 base64url、不带填充，恰好 43 个字符；散列值是值的 UTF-8 字节的 SHA-256（安全设计
 * 3.1 第 2 条），数据库里只存散列值，令牌本身不落盘。
 *
 * <p>不按值比较：{@code hash} 是字节数组，record 对它用引用相等，所以不要把令牌放进集合或当作 map 的键；要比较散列值，用 {@code
 * Arrays.equals}。{@link #toString()} 不输出令牌的值（CLAUDE.md：令牌不进日志）。
 */
public record SessionToken(String value, byte[] hash) {

  /** 令牌的字节数：256 位（安全设计 3.1 第 1 条）。 */
  private static final int TOKEN_BYTES = 32;

  /** 生成一个新令牌：32 字节的随机数编码成 base64url 的值，散列值随之算出。 */
  public static SessionToken generate(SecureRandom random) {
    Objects.requireNonNull(random, "随机数生成器不能为空");
    byte[] bytes = new byte[TOKEN_BYTES];
    random.nextBytes(bytes);
    String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    return new SessionToken(value, hashOf(value));
  }

  /**
   * 从 Cookie 里解析令牌：值要能解码成恰好 {@value #TOKEN_BYTES} 个字节，否则返回 empty。
   *
   * <p>解码不出来的值（不是 base64url）和长度不对的值都当“没有会话”处理，不抛异常。
   */
  public static Optional<SessionToken> fromCookie(String cookieValue) {
    if (cookieValue == null) {
      return Optional.empty();
    }
    byte[] decoded;
    try {
      decoded = Base64.getUrlDecoder().decode(cookieValue);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    if (decoded.length != TOKEN_BYTES) {
      return Optional.empty();
    }
    return Optional.of(new SessionToken(cookieValue, hashOf(cookieValue)));
  }

  /** 散列值：值的 UTF-8 字节的 SHA-256（安全设计 3.1 第 2 条）。 */
  private static byte[] hashOf(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 在每个 Java 平台上都存在", e);
    }
  }

  /** 不输出令牌的值：日志、异常消息和测试的失败输出里都不能出现它（CLAUDE.md）。 */
  @Override
  public String toString() {
    return "SessionToken[已脱敏]";
  }
}
