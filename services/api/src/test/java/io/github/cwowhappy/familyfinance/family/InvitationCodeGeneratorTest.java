package io.github.cwowhappy.familyfinance.family;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.family.domain.service.InvitationCodeGenerator;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 邀请码的生成和规范化（FS-ACC-04；设计 1.2 节、2.2 节末段；决策 12）。 用例是 INV-U01、INV-U02，见 test-cases/邀请.md 第 1 节。
 *
 * <p>纯单元测试，不起框架：生成用 {@link InvitationCodeGenerator#next()}，规范化是它上面的静态方法—— check、accept
 * 读请求的地方都调它（规范化的唯一一处）。
 */
class InvitationCodeGeneratorTest {

  /** 合格的格式：8 位，每一位都在 2 到 9、A 到 Z 里且不是 I、O（和数据库的 {@code ck_invitations_code} 一致）。 */
  private static final String VALID_FORMAT = "^[2-9A-HJ-NP-Z]{8}$";

  @Test
  @DisplayName("连续生成 1000 个邀请码：每个 8 位、每一位都合格、1000 个互不相同（INV-U01）")
  void generatesThousandDistinctValidCodes() {
    // INV-U01（FS-ACC-04 处理逻辑第 1 步；数据模型 3.5 节；验收 7）
    InvitationCodeGenerator generator = new InvitationCodeGenerator();
    Set<String> codes = new HashSet<>();

    for (int i = 0; i < 1000; i++) {
      String code = generator.next();
      assertThat(code).as("第 %d 个码", i + 1).hasSize(8);
      assertThat(code).matches(VALID_FORMAT);
      codes.add(code);
    }

    assertThat(codes).hasSize(1000);
  }

  /** INV-U02 的表驱动：正文里的码和规范化之后是否合格。 */
  static Stream<Arguments> rawCodes() {
    return Stream.of(
        Arguments.of(" abcdefgh ", "ABCDEFGH", true),
        Arguments.of("abcd-efgh", "ABCDEFGH", true),
        Arguments.of("ABCD EFGH", "ABCDEFGH", true),
        Arguments.of("abcdEFGH", "ABCDEFGH", true),
        Arguments.of("ABCDEFG", "ABCDEFG", false),
        Arguments.of("ABCDEFG0", "ABCDEFG0", false));
  }

  @ParameterizedTest(name = "“{0}”规范化之后是“{1}”，合格：{2}")
  @MethodSource("rawCodes")
  @DisplayName("规范化：去首尾空白、转大写、去掉中间的连字符和空格；之后不是 8 位或字符合 0、1、I、O 的不合格（INV-U02）")
  void normalizesAndChecksFormat(String raw, String normalized, boolean valid) {
    // INV-U02（设计 2.2 节末段；补充说明第 9 条）
    assertThat(InvitationCodeGenerator.normalize(raw)).isEqualTo(normalized);
    assertThat(InvitationCodeGenerator.hasValidFormat(normalized)).isEqualTo(valid);
  }

  @Test
  @DisplayName("对 null 的防御：normalize 给空串、hasValidFormat 不合格（接口的码有 @NotBlank 兜着，这里是纯函数自己的口径）")
  void nullInputIsHandledDefensively() {
    assertThat(InvitationCodeGenerator.normalize(null)).isEmpty();
    assertThat(InvitationCodeGenerator.hasValidFormat(null)).isFalse();
  }
}
