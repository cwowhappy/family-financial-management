package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 流水查找的条件（FS-TXN-05；F-003 设计 1.4 节）：条件之间是“并且”，多选之内是“或者”； 每一项都可以为空，为空是不筛——集合存成空集、关键词存成 {@code
 * null}。用 {@link #of} 构造：它把关键词规范化成给 {@code like … escape '\'} 用的模式（去掉首尾空白、转小写、 {@code %}、{@code
 * _}、{@code \} 前加转义字符，前后包上 {@code %}，只含空白等于没传），把集合里的空值剔掉。
 *
 * <p>{@code categoryIds} 是应用服务已经展开成含下级的集合（F-003 决策 03）；{@code principal} 是 {@code null} 全部、{@code
 * true} 只看本金往来、{@code false} 只看不是本金往来的。{@code memberProfileIds} 按成员档案筛（F-004 设计 1.5 节）， 之内也是“或者”。
 */
public record TransactionFilter(
    Set<UUID> accountIds,
    Set<UUID> categoryIds,
    Set<TransactionType> types,
    String keyword,
    LocalDate dateFrom,
    LocalDate dateTo,
    BigDecimal amountMin,
    BigDecimal amountMax,
    Boolean principal,
    Set<UUID> memberProfileIds) {

  /** like 的转义字符：用户的 {@code %}、{@code _} 和它自己都按它转义（F-003 设计 1.4 节）。 */
  public static final char ESCAPE_CHAR = '\\';

  public TransactionFilter {
    accountIds = withoutNulls(accountIds);
    categoryIds = withoutNulls(categoryIds);
    types = withoutNulls(types);
    memberProfileIds = withoutNulls(memberProfileIds);
  }

  /**
   * 规范化的静态工厂：集合为 {@code null}、为空或含空值都视为不筛（存成空集，不含 {@code null} 元素）； 关键词去掉首尾空白、转小写、转义 {@code %}
   * {@code _} {@code \} 并包上 {@code %}，只含空白时是 {@code null}；其余的字段原样保留。
   */
  public static TransactionFilter of(
      Collection<UUID> accountIds,
      Collection<UUID> categoryIds,
      Collection<TransactionType> types,
      String keyword,
      LocalDate dateFrom,
      LocalDate dateTo,
      BigDecimal amountMin,
      BigDecimal amountMax,
      Boolean principal,
      Collection<UUID> memberProfileIds) {
    return new TransactionFilter(
        withoutNulls(accountIds),
        withoutNulls(categoryIds),
        withoutNulls(types),
        keywordPattern(keyword),
        dateFrom,
        dateTo,
        amountMin,
        amountMax,
        principal,
        withoutNulls(memberProfileIds));
  }

  /**
   * 关键词到 like 模式：去掉首尾空白、转小写、把 {@code %}、{@code _}、{@code \} 转义、前后包上 {@code %}；只含空白时是 {@code null}。
   */
  private static String keywordPattern(String keyword) {
    if (keyword == null) {
      return null;
    }
    String lowered = keyword.strip().toLowerCase(Locale.ROOT);
    if (lowered.isEmpty()) {
      return null;
    }
    StringBuilder pattern = new StringBuilder(lowered.length() + 2).append('%');
    for (int i = 0; i < lowered.length(); i++) {
      char ch = lowered.charAt(i);
      if (ch == ESCAPE_CHAR || ch == '%' || ch == '_') {
        pattern.append(ESCAPE_CHAR);
      }
      pattern.append(ch);
    }
    return pattern.append('%').toString();
  }

  /** 剔掉集合里的 {@code null} 元素；集合本身为 {@code null} 时是空集。 */
  private static <T> Set<T> withoutNulls(Collection<T> values) {
    if (values == null) {
      return Set.of();
    }
    return values.stream().filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
  }
}
