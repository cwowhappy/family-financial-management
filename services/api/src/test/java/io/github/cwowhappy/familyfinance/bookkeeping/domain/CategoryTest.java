package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 账本的分类。用例是 CAT-U01 到 CAT-U04，见 test-cases/分类与标签.md。
 *
 * <p>写方法（{@code create}、{@code change}、{@code hide}、{@code unhide}）的时间由调用方传入，
 * 聚合里不存时钟（全局约束的“时间”一条）；复制预置分类的用例在最前面。
 */
class CategoryTest {

  /** 用例里的 T0：创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final Instant T1 = Instant.parse("2026-06-02T00:00:00Z");

  private static final Instant T2 = Instant.parse("2026-06-03T00:00:00Z");

  private static final Instant T3 = Instant.parse("2026-06-04T00:00:00Z");

  private static final UUID LEDGER_ID = UUID.randomUUID();

  private static final UUID CREATED_BY = UUID.randomUUID();

  @Test
  @DisplayName("复制预置分类：各字段照种子行，创建时间和修改时间都写成传入的 now")
  void copyOfTemplateWritesTimestampsFromNow() {
    UUID id = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();

    Category category =
        Category.copyOfTemplate(
            id,
            ledgerId,
            new CategoryTemplateView(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                CategoryType.EXPENSE,
                "餐饮",
                false,
                false,
                1),
            T0);

    assertThat(category.getId()).isEqualTo(id);
    assertThat(category.getLedgerId()).isEqualTo(ledgerId);
    assertThat(category.getType()).isEqualTo(CategoryType.EXPENSE);
    assertThat(category.getName()).isEqualTo("餐饮");
    assertThat(category.getParentId()).isEmpty();
    assertThat(category.getIcon()).isEmpty();
    assertThat(category.isPassiveIncome()).isFalse();
    assertThat(category.isPrincipalFlow()).isFalse();
    assertThat(category.isPreset()).isTrue();
    assertThat(category.getSortOrder()).isEqualTo(1);
    assertThat(category.getCreatedBy()).isEmpty();
    assertThat(category.getCreatedAt()).isEqualTo(T0);
    assertThat(category.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("新增自定义分类：名称去掉首尾空白，预置标记为假、状态正常，各字段照传入的值")
  void createCustomCategoryHasDefaults() {
    // CAT-U01（FS-TXN-02 处理逻辑第 2 步；验收 2）
    UUID id = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();
    UUID parentId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();

    Category category =
        Category.create(
            id,
            ledgerId,
            CategoryType.EXPENSE,
            " 咖啡 ",
            Optional.of(parentId),
            Optional.empty(),
            false,
            false,
            createdBy,
            3,
            T0);

    assertThat(category.getId()).isEqualTo(id);
    assertThat(category.getLedgerId()).isEqualTo(ledgerId);
    assertThat(category.getType()).isEqualTo(CategoryType.EXPENSE);
    assertThat(category.getName()).isEqualTo("咖啡");
    assertThat(category.getParentId()).contains(parentId);
    assertThat(category.getIcon()).isEmpty();
    assertThat(category.isPassiveIncome()).isFalse();
    assertThat(category.isPrincipalFlow()).isFalse();
    assertThat(category.isPreset()).isFalse();
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(category.getSortOrder()).isEqualTo(3);
    assertThat(category.getCreatedBy()).contains(createdBy);
    assertThat(category.getCreatedAt()).isEqualTo(T0);
    assertThat(category.getUpdatedAt()).isEqualTo(T0);
    assertThat(category.isNew()).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creationsThatViolateTheRules")
  @DisplayName("新增时违反输入规则的被拦下：名称空、只有空白、超过 10 个字、支出分类带被动收入标记")
  void createRejectsInvalidInput(String description, ThrowingCallable creation, String keyword) {
    // CAT-U02（FS-TXN-02 输入字段；验收 2、4）：每行只违反一条，异常里带对应的关键词，不构造出对象
    assertThatThrownBy(creation::call)
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getMessage()).contains(keyword);
            });
  }

  static Stream<Arguments> creationsThatViolateTheRules() {
    return Stream.of(
        arguments("名称空", (ThrowingCallable) () -> create("", false), "名称"),
        arguments("名称只有空白", (ThrowingCallable) () -> create("   ", false), "名称"),
        arguments("名称 11 个字", (ThrowingCallable) () -> create("咖".repeat(11), false), "名称"),
        arguments(
            "支出分类带被动收入标记",
            (ThrowingCallable)
                () ->
                    Category.create(
                        UUID.randomUUID(),
                        LEDGER_ID,
                        CategoryType.EXPENSE,
                        "咖啡",
                        Optional.empty(),
                        Optional.empty(),
                        true,
                        false,
                        CREATED_BY,
                        1,
                        T0),
            "被动收入"));
  }

  @Test
  @DisplayName("新增时名称恰好 10 个字：过了上限的边界，构造出对象（CAT-U02 的边界）")
  void createAcceptsNameOfExactlyTenCharacters() {
    Category category = create("咖".repeat(10), false);

    assertThat(category.getName()).isEqualTo("咖".repeat(10));
  }

  @Test
  @DisplayName("修改分类：名称、图标、父分类、排序和标记都改，类型和状态不变；不合法的输入被拦下且对象不变")
  void changeUpdatesDetailsAndRejectsInvalidOnes() {
    // CAT-U03（FS-TXN-02 处理逻辑第 3 步；SET-R01；验收 7、9）
    UUID diningId = UUID.randomUUID();
    UUID shoppingId = UUID.randomUUID();
    Category category =
        Category.create(
            UUID.randomUUID(),
            LEDGER_ID,
            CategoryType.EXPENSE,
            "咖啡",
            Optional.of(diningId),
            Optional.empty(),
            false,
            false,
            CREATED_BY,
            1,
            T0);

    category.change(Optional.of(shoppingId), 4, " 咖啡豆 ", Optional.of("coffee"), false, true, T1);

    assertThat(category.getParentId()).contains(shoppingId);
    assertThat(category.getSortOrder()).isEqualTo(4);
    assertThat(category.getName()).isEqualTo("咖啡豆");
    assertThat(category.getIcon()).contains("coffee");
    assertThat(category.isPassiveIncome()).isFalse();
    assertThat(category.isPrincipalFlow()).isTrue();
    assertThat(category.getType()).isEqualTo(CategoryType.EXPENSE);
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(category.isPreset()).isFalse();
    assertThat(category.getCreatedBy()).contains(CREATED_BY);
    assertThat(category.getCreatedAt()).isEqualTo(T0);
    assertThat(category.getUpdatedAt()).isEqualTo(T1);

    // 名称 11 个字：抛异常，对象不变
    assertThatThrownBy(() ->
            category.change(
                Optional.of(shoppingId), 4, "咖".repeat(11), Optional.of("coffee"), false, true, T1))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getMessage()).contains("名称");
            });
    assertThat(category.getName()).isEqualTo("咖啡豆");
    assertThat(category.getUpdatedAt()).isEqualTo(T1);

    // 支出分类带被动收入标记：抛异常，对象不变
    assertThatThrownBy(() ->
            category.change(
                Optional.of(shoppingId), 4, "咖啡豆", Optional.of("coffee"), true, true, T1))
        .isInstanceOfSatisfying(
            DomainException.class, thrown -> assertThat(thrown.getMessage()).contains("被动收入"));
    assertThat(category.isPassiveIncome()).isFalse();
    assertThat(category.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("隐藏和取消隐藏：状态在正常和已隐藏之间切换，重复调用不抛、状态和修改时间不变")
  void hideAndUnhideToggleStatusIdempotently() {
    // CAT-U04（FS-TXN-02 处理逻辑第 4 步；验收 11、13）：已是目标状态时不做任何事（设计 1.2 节）
    Category category = create("咖啡", false);

    category.hide(T1);
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(category.getUpdatedAt()).isEqualTo(T1);

    // 已隐藏的再隐藏：不做任何事，修改时间不变
    category.hide(T2);
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(category.getUpdatedAt()).isEqualTo(T1);

    category.unhide(T2);
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(category.getUpdatedAt()).isEqualTo(T2);

    // 正常的再取消隐藏：不做任何事，修改时间不变
    category.unhide(T3);
    assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(category.getUpdatedAt()).isEqualTo(T2);
  }

  /** 用传入的名称和被动收入标记构造一个自定义的一级支出分类，其余取固定值。 */
  private static Category create(String name, boolean passiveIncome) {
    return Category.create(
        UUID.randomUUID(),
        LEDGER_ID,
        CategoryType.EXPENSE,
        name,
        Optional.empty(),
        Optional.empty(),
        passiveIncome,
        false,
        CREATED_BY,
        1,
        T0);
  }
}
