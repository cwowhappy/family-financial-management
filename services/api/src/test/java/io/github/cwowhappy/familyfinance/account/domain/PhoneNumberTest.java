package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 手机号的值对象。用例是 VC-U01（需求第 5 条，见 test-cases/手机号与验证码.md）和 ENC-U05（需求第 36、37 条，见 test-cases/加密与盲索引.md）。
 */
class PhoneNumberTest {

  @Test
  @DisplayName("合法的 11 位号码通过，规范形式是 +86 加 11 位；前后空白先去掉（VC-U01）")
  void accepts11DigitsAndNormalizesToE164() {
    // VC-U01（需求第 5 条）：去空白后整体匹配 1[3-9]\d{9}，保存成 E.164 的规范形式
    assertThat(PhoneNumber.of("13812345678").value()).isEqualTo("+8613812345678");
    assertThat(PhoneNumber.of(" 13900000001 ").value()).isEqualTo("+8613900000001");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidInputs")
  @DisplayName("不合形式的输入抛 IllegalArgumentException（VC-U01）")
  void rejectsInvalid(String raw) {
    // VC-U01：第二位是 2、10 位、12 位、+86 形式、空串都不收（of 只收去掉空白后的 11 位）
    assertThatIllegalArgumentException().isThrownBy(() -> PhoneNumber.of(raw));
  }

  static Stream<Arguments> invalidInputs() {
    return Stream.of(
        arguments("12812345678"),
        arguments("1381234567"),
        arguments("138123456789"),
        arguments("+8613812345678"),
        arguments(""));
  }

  @Test
  @DisplayName("ofE164 只收恰好 +86 加 11 位，互相不放宽")
  void ofE164AcceptsOnlyExactlyPlus86And11Digits() {
    // 设计 1.3 节：两个工厂互相不放宽（VC-U01 的表里没有 ofE164 这一步）
    assertThat(PhoneNumber.ofE164("+8613812345678").value()).isEqualTo("+8613812345678");
    assertThatIllegalArgumentException().isThrownBy(() -> PhoneNumber.ofE164("13812345678"));
    assertThatIllegalArgumentException().isThrownBy(() -> PhoneNumber.ofE164(" +8613812345678"));
    assertThatIllegalArgumentException().isThrownBy(() -> PhoneNumber.ofE164("+861381234567"));
  }

  @Test
  @DisplayName("null 抛 NullPointerException（照 Username.of 的写法）")
  void rejectsNull() {
    assertThatNullPointerException().isThrownBy(() -> PhoneNumber.of(null));
    assertThatNullPointerException().isThrownBy(() -> PhoneNumber.ofE164(null));
  }

  @Test
  @DisplayName("masked() 与 toString() 都是 138****5678：日志参数和异常消息里天然是掩码（ENC-U05）")
  void maskedAndToStringAreBothMasked() {
    // ENC-U05（需求第 36、37 条；安全与隐私规范第 6 章第 2 条）：前 3 后 4，toString() 与 masked() 同值
    PhoneNumber phone = PhoneNumber.of("13812345678");

    assertThat(phone.masked()).isEqualTo("138****5678");
    assertThat(phone.toString()).isEqualTo("138****5678");
    assertThat(String.format("用户 %s 的绑定已更新", phone)).isEqualTo("用户 138****5678 的绑定已更新");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> {
          throw new IllegalArgumentException("绑定的号码是 " + phone);
        })
        .withMessage("绑定的号码是 138****5678");
  }
}
