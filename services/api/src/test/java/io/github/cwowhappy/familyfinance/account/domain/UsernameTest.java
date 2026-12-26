package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 用户名的值对象。用例是 ACC-U01、ACC-U02（Q-36 默认处理第 1 条），见 test-cases/账号安全.md。 */
class UsernameTest {

  @ParameterizedTest(name = "{0}")
  @MethodSource("validUsernames")
  @DisplayName("合法的用户名通过，存成小写")
  void acceptsValidAndLowercases(String raw, String expected) {
    // ACC-U01（Q-36 默认处理第 1 条）
    Username username = Username.of(raw);

    assertThat(username.value()).isEqualTo(expected);
    assertThat(Username.of("Zhang")).isEqualTo(Username.of("zhang"));
  }

  static Stream<Arguments> validUsernames() {
    return Stream.of(
        arguments("zhang", "zhang"),
        arguments("Zhang_San01", "zhang_san01"),
        arguments("ab1", "ab1"),
        arguments("A".repeat(32), "a".repeat(32)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidUsernames")
  @DisplayName("不合法的用户名抛异常")
  void rejectsInvalid(String raw) {
    // ACC-U02（Q-36 默认处理第 1 条）
    assertThatIllegalArgumentException().isThrownBy(() -> Username.of(raw));
  }

  static Stream<String> invalidUsernames() {
    return Stream.of(
        "a1", "a".repeat(33), "1abc", "_abc", "ab c", "a-b", "张三三", "ｚｈａｎｇ", " zhang", "");
  }
}
