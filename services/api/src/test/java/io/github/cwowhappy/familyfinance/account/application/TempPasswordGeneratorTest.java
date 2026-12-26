package io.github.cwowhappy.familyfinance.account.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 临时密码的生成器（设计 5.2 节）。用例是 ACC-U20 的前提，见 test-cases/账号安全.md。
 *
 * <p>不启动 Spring，用真实的随机数：生成是纯函数，多生成几轮才能撞见字符集写错的情形。
 */
class TempPasswordGeneratorTest {

  /** 临时密码允许的字符：字母去掉 O、l、I，数字去掉 0、1（设计 5.2 节）。 */
  private static final String ALLOWED_CHARS = "[A-HJ-NP-Za-km-z2-9]";

  private final SecureRandom random = new SecureRandom();

  private final TempPasswordGenerator generator = new TempPasswordGenerator();

  @Test
  @DisplayName("生成的临时密码是 16 位，不含 0、O、1、l、I")
  void generatesSixteenCharsFromAllowedAlphabet() {
    // 生成 100 轮：字符集里混进了被去掉的字符时，总会有一轮撞上
    for (int i = 0; i < 100; i++) {
      String password = generator.generate(random);
      assertThat(password).hasSize(16).matches(ALLOWED_CHARS + "{16}");
    }
  }

  @Test
  @DisplayName("字符集恰好是“大小写字母去掉 O、I、l，数字去掉 0、1”的那一组：57 个、没有重复（设计 5.2 节）")
  void alphabetIsExactlyTheAllowedSet() {
    // 正则只查“生成的字符都在允许的集合里”，查不出集合本身多一个或少一个：这里直接比对集合
    String allLettersAndDigits =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ" + "abcdefghijklmnopqrstuvwxyz" + "0123456789";
    String expected = sorted(allLettersAndDigits.chars().filter(c -> "OI0l1".indexOf(c) < 0));
    assertThat(TempPasswordGenerator.ALPHABET).hasSize(57);
    assertThat(TempPasswordGenerator.ALPHABET.chars().boxed().toList()).doesNotHaveDuplicates();
    assertThat(sorted(TempPasswordGenerator.ALPHABET.chars())).isEqualTo(expected);
  }

  /** 把字符流拼成按码点排序的字符串：两个集合相等时排序后的字符串相等。 */
  private static String sorted(IntStream chars) {
    return chars
        .sorted()
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
        .toString();
  }

  @Test
  @DisplayName("两次生成的临时密码互不相同")
  void twoGenerationsDiffer() {
    assertThat(generator.generate(random)).isNotEqualTo(generator.generate(random));
  }
}
