package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 查找条件的规范化（test-cases/流水查找.md 第 1 节，SRCH-U01、SRCH-U02）： {@link TransactionFilter#of} 把关键词做成 like
 * 的模式、把空集合和含空值的集合当成不筛； 其余的字段原样保留。纯单元，不连数据库。
 */
class TransactionFilterTest {

  @ParameterizedTest(name = "关键词 “{0}” 规范化成 {1}")
  @MethodSource("keywordCases")
  @DisplayName("关键词规范化：去首尾空白、转小写、转义 % _ \\ 并包上 %，只含空白时是 null（SRCH-U01）")
  void keywordIsNormalizedIntoLikePattern(String input, String expected) {
    TransactionFilter filter =
        TransactionFilter.of(
            List.of(), List.of(), List.of(), input, null, null, null, null, null, null);

    assertThat(filter.keyword()).isEqualTo(expected);
  }

  /** SRCH-U01 的表驱动：期望值是给 {@code like … escape '\'} 用的模式（Java 字面量里 \\ 是一个反斜杠）。 */
  static Stream<Arguments> keywordCases() {
    return Stream.of(
        Arguments.of(" 午饭 ", "%午饭%"),
        Arguments.of("KFC", "%kfc%"),
        Arguments.of("50%", "%50\\%%"),
        Arguments.of("a_b", "%a\\_b%"),
        Arguments.of("C:\\x", "%c:\\\\x%"),
        Arguments.of("   ", null),
        Arguments.of("", null));
  }

  @Test
  @DisplayName("空集合、含空值的集合、空白的关键词都视为不筛，其余字段原样（SRCH-U02）")
  void emptyAndNullValuedCollectionsMeanNoFilter() {
    // 三个集合传空集：其余字段原样保留
    TransactionFilter withValues =
        TransactionFilter.of(
            List.of(),
            List.of(),
            List.of(),
            null,
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 27),
            new BigDecimal("12.50"),
            new BigDecimal("300"),
            Boolean.TRUE,
            List.of());
    assertThat(withValues.accountIds()).isEmpty();
    assertThat(withValues.categoryIds()).isEmpty();
    assertThat(withValues.types()).isEmpty();
    assertThat(withValues.keyword()).isNull();
    assertThat(withValues.dateFrom()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(withValues.dateTo()).isEqualTo(LocalDate.of(2026, 12, 27));
    assertThat(withValues.amountMin()).isEqualByComparingTo("12.50");
    assertThat(withValues.amountMax()).isEqualByComparingTo("300");
    assertThat(withValues.principal()).isTrue();
    assertThat(withValues.memberProfileIds()).isEmpty();

    // 三个集合传含空值的集合：也视为不筛（集合里不留下 null）
    TransactionFilter withNulls =
        TransactionFilter.of(
            Arrays.asList((UUID) null),
            Arrays.asList((UUID) null),
            Arrays.asList((TransactionType) null),
            "   ",
            null,
            null,
            null,
            null,
            null,
            Arrays.asList((UUID) null));
    assertThat(withNulls.accountIds()).isEmpty();
    assertThat(withNulls.categoryIds()).isEmpty();
    assertThat(withNulls.types()).isEmpty();
    assertThat(withNulls.keyword()).isNull();
    assertThat(withNulls.memberProfileIds()).isEmpty();
  }

  @Test
  @DisplayName("成员档案的集合：空集是不筛、剔除空值、重复的标识去重（F-004 设计 1.5 节，照 accountIds 的口径）")
  void memberProfileIdsAreNormalizedLikeAccountIds() {
    UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");

    TransactionFilter filter =
        TransactionFilter.of(
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            null,
            null,
            null,
            null,
            Arrays.asList(first, null, second, first));

    assertThat(filter.memberProfileIds())
        .as("空值剔掉、重复的标识只留一个")
        .containsExactlyInAnyOrder(first, second);
  }
}
