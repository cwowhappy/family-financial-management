package io.github.cwowhappy.familyfinance.account.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.account.domain.exception.AccountErrorCode;
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordEqualsUsernameException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordWeakException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 口令规则的领域服务。用例是 ACC-U10 到 ACC-U12（FS-ACC-01 异常第 3 条），见 test-cases/账号安全.md。 */
class PasswordPolicyDomainServiceTest {

  private final PasswordPolicyDomainService service = new PasswordPolicyDomainService();

  @ParameterizedTest(name = "{0}")
  @MethodSource("lengths")
  @DisplayName("长度按码点数算：8 到 64 个字符通过，其余不通过")
  void rejectsWrongLengthByCodePoints(String password, boolean rejected) {
    // ACC-U10（设计 2.3 节）
    if (rejected) {
      assertThatThrownBy(() -> service.validate(password, "zhangsan"))
          .isInstanceOfSatisfying(
              DomainException.class,
              e -> {
                assertThat(e.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
                assertThat(e.getDetails())
                    .singleElement()
                    .satisfies(detail -> {
                      assertThat(detail.field()).isEqualTo("password");
                      assertThat(detail.code()).isEqualTo("SIZE");
                      assertThat(detail.message()).isEqualTo("密码必须是 8 到 64 个字符");
                    });
              });
    } else {
      assertThatCode(() -> service.validate(password, "zhangsan")).doesNotThrowAnyException();
    }
  }

  static Stream<Arguments> lengths() {
    return Stream.of(
        arguments("aB3$def", true), // 7 个字符
        arguments("Zx9!vQ2m", false), // 8 个字符
        arguments("x".repeat(64), false), // 64 个字符
        arguments("x".repeat(65), true), // 65 个字符
        arguments("😀".repeat(32), false)); // 32 个表情，64 个 UTF-16 单元
  }

  @Test
  @DisplayName("等于用户名（不分大小写）不通过")
  void rejectsPasswordEqualToUsernameIgnoringCase() {
    // ACC-U11（FS-ACC-01 异常第 3 条）
    assertThatThrownBy(() -> service.validate("zhangsan", "zhangsan"))
        .isInstanceOfSatisfying(
            PasswordEqualsUsernameException.class,
            e ->
                assertThat(e.getErrorCode())
                    .isEqualTo(AccountErrorCode.ACC_PASSWORD_EQUALS_USERNAME));
    assertThatThrownBy(() -> service.validate("ZhangSan", "zhangsan"))
        .isInstanceOf(PasswordEqualsUsernameException.class);
    assertThatCode(() -> service.validate("zhangsan1", "zhangsan")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("常见弱口令不通过（不分大小写）")
  void rejectsWeakPasswordIgnoringCase() {
    // ACC-U12（FS-ACC-01 异常第 3 条）
    assertThatThrownBy(() -> service.validate("password", null))
        .isInstanceOfSatisfying(
            PasswordWeakException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(AccountErrorCode.ACC_PASSWORD_WEAK));
    assertThatThrownBy(() -> service.validate("PASSWORD", null))
        .isInstanceOf(PasswordWeakException.class);
    assertThatCode(() -> service.validate("correct-horse-9", null)).doesNotThrowAnyException();
  }
}
