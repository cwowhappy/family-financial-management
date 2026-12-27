package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 账本的分类：复制预置分类的时间由调用方传入，不由回调取（全局约束的“时间”一条）。 */
class CategoryTest {

  /** 复制发生（创建账本的事务里）的时刻。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  @Test
  @DisplayName("复制预置分类：各字段照种子行，创建时间和修改时间都写成传入的 now")
  void copyOfTemplateWritesTimestampsFromNow() {
    UUID id = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();

    Category category =
        Category.copyOfTemplate(
            id,
            ledgerId,
            new CategoryTemplateView(CategoryType.EXPENSE, "餐饮", false, false, 1),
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
}
