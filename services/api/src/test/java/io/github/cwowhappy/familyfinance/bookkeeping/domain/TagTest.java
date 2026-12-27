package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 标签。用例是 TAG-U01 到 TAG-U03，见 test-cases/分类与标签.md。
 *
 * <p>写方法（{@code create}、{@code rename}）的时间由调用方传入，聚合里不存时钟（全局约束的“时间”一条）。
 */
class TagTest {

  /** 用例里的 T0：创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  @Test
  @DisplayName("新增标签：名称去掉首尾空白，创建人和创建、修改时间照传入的值（TAG-U01）")
  void createTrimsNameAndUsesGivenValues() {
    // TAG-U01（FS-SET-02 处理逻辑第 8 步；验收 27）
    UUID id = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();

    Tag tag = Tag.create(id, ledgerId, " 可报销 ", createdBy, T0);

    assertThat(tag.getId()).isEqualTo(id);
    assertThat(tag.getLedgerId()).isEqualTo(ledgerId);
    assertThat(tag.getName()).isEqualTo("可报销");
    assertThat(tag.getCreatedBy()).contains(createdBy);
    assertThat(tag.getCreatedAt()).isEqualTo(T0);
    assertThat(tag.getUpdatedAt()).isEqualTo(T0);
    assertThat(tag.isNew()).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creationsThatViolateTheRules")
  @DisplayName("新增时名称空、只有空白、超过 20 个字都被拦下，不构造出对象（TAG-U02）")
  void createRejectsInvalidNames(String description, ThrowingCallable creation) {
    // TAG-U02（FS-SET-02 输入字段；验收 27）：每行只违反一条，异常里带“名称”
    assertThatThrownBy(creation::call)
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getMessage()).contains("名称");
            });
  }

  static Stream<Arguments> creationsThatViolateTheRules() {
    return Stream.of(
        arguments("名称空", (ThrowingCallable) () -> create("")),
        arguments("名称只有空白", (ThrowingCallable) () -> create("   ")),
        arguments("名称 21 个字", (ThrowingCallable) () -> create("签".repeat(21))));
  }

  @Test
  @DisplayName("新增时名称恰好 20 个字：过了上限的边界，构造出对象（TAG-U02 的边界）")
  void createAcceptsNameOfExactlyTwentyCharacters() {
    Tag tag = create("签".repeat(20));

    assertThat(tag.getName()).isEqualTo("签".repeat(20));
  }

  @Test
  @DisplayName("改名：名称去掉首尾空白、修改时间更新；不合法的输入被拦下且对象不变（TAG-U03）")
  void renameTrimsNameAndRejectsInvalidOnes() {
    // TAG-U03（FS-SET-02 处理逻辑第 8 步；验收 28）
    Tag tag = create("可报销");

    tag.rename(" 报销 ", T1);

    assertThat(tag.getName()).isEqualTo("报销");
    assertThat(tag.getCreatedAt()).isEqualTo(T0);
    assertThat(tag.getUpdatedAt()).isEqualTo(T1);

    // 名称空：抛异常，名称和修改时间不变（失败这次传一个更晚的时刻，修改时间若被先改后校验就拦得住）
    assertThatThrownBy(() -> tag.rename("", T1.plusSeconds(60)))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getMessage()).contains("名称");
            });
    assertThat(tag.getName()).isEqualTo("报销");
    assertThat(tag.getUpdatedAt()).isEqualTo(T1);
  }

  /** 用传入的名称构造一个标签，其余取固定值。 */
  private static Tag create(String name) {
    return Tag.create(UUID.randomUUID(), UUID.randomUUID(), name, UUID.randomUUID(), T0);
  }
}
