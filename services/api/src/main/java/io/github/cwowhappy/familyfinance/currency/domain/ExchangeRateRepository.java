package io.github.cwowhappy.familyfinance.currency.domain;

import java.time.LocalDate;
import java.util.Optional;

/** 汇率的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）；只有按日期读和 upsert 写两种（设计 1.2.2 节）。 */
public interface ExchangeRateRepository {

  /** 按币种对取不晚于 date 的最新一条；一条都没有返回空（设计 1.2.3 节的三段规则的数据层）。 */
  Optional<ExchangeRate> findLatestAtOrBefore(String source, String target, LocalDate date);

  /**
   * 每日任务和补拉写数据：同键（源、目标、日期）覆盖，{@code updated_at} 刷新，原来的标识和创建时间保留。
   *
   * <p>它绕过持久化上下文（原生 SQL 的 {@code INSERT … ON CONFLICT … DO UPDATE}）： 调用方不要在同一个事务里把同键的 {@link
   * ExchangeRate} 聚合当成最新的来读（照 {@code JpaTransactions} 批量更新接口上的先例）。
   */
  void upsert(ExchangeRate rate);
}
