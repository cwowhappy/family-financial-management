package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 会话令牌。用例是 ACC-U14 的一部分（安全设计 3.1 第 1、2 条），见 test-cases/账号安全.md。 */
class SessionTokenTest {

  private final SecureRandom random = new SecureRandom();

  @Test
  @DisplayName("生成 43 个字符的 base64url 值和它的 SHA-256 散列值")
  void generates43CharUrlSafeValueAndSha256Hash() {
    // ACC-U14（安全设计 3.1 第 1、2 条）：令牌是 32 字节的随机数，数据库里存它的散列值
    SessionToken token = SessionToken.generate(random);

    assertThat(token.value()).hasSize(43).matches("[A-Za-z0-9_-]+").doesNotContain("=");
    assertThat(token.hash()).hasSize(32);
    assertThat(token.hash()).isEqualTo(sha256(token.value()));
    // 令牌是安全随机数：两次生成的值不同
    assertThat(SessionToken.generate(random).value()).isNotEqualTo(token.value());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("malformedCookieValues")
  @DisplayName("解析不出恰好 32 个字节的 Cookie 值返回 empty")
  void rejectsMalformedCookieValues(String label, String cookieValue) {
    // ACC-U14（安全设计 3.1 第 1 条）：不是 32 字节的随机数就不是会话令牌
    assertThat(SessionToken.fromCookie(cookieValue)).isEmpty();
  }

  static Stream<Arguments> malformedCookieValues() {
    String decodesTo31Bytes = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[31]);
    return Stream.of(
        arguments("没有值", null),
        arguments("空串", ""),
        arguments("含 +", "abc+def"),
        arguments("解码后 31 个字节", decodesTo31Bytes),
        arguments("200 个字符的乱码", "x".repeat(200)));
  }

  @Test
  @DisplayName("合法的 Cookie 值解析回令牌，散列值和生成时一致")
  void roundTripsACookieValue() {
    SessionToken token = SessionToken.generate(random);

    assertThat(SessionToken.fromCookie(token.value()))
        .hasValueSatisfying(parsed -> {
          assertThat(parsed.value()).isEqualTo(token.value());
          assertThat(parsed.hash()).isEqualTo(token.hash());
        });
  }

  @Test
  @DisplayName("toString 不输出令牌的值：日志和异常消息里不能出现它")
  void toStringDoesNotLeakTheTokenValue() {
    // CLAUDE.md：令牌不进日志；record 默认的 toString 会把值原样输出
    SessionToken token = SessionToken.generate(random);

    assertThat(token.toString()).doesNotContain(token.value());
    assertThat(SessionToken.fromCookie(token.value()).orElseThrow().toString())
        .doesNotContain(token.value());
  }

  /** 令牌的散列值：值的 UTF-8 字节的 SHA-256，和实现里算的同一道。 */
  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 在每个 Java 平台上都存在", e);
    }
  }
}
