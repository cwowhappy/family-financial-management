package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaExchangeRates extends JpaRepository<ExchangeRate, UUID> {

  /**
   * 按币种对取不晚于 date 的最新一条（设计 1.2.3 节三段规则的数据层）：{@code rateDate <= date} 按日期降序取第一条， 一条都没有返回空。条件里 {@code
   * (source_currency, target_currency, rate_date)} 走 {@code ux_exchange_rates_pair_date} 的前缀。
   */
  @Query(
      "select r from ExchangeRate r"
          + " where r.sourceCurrency = :source and r.targetCurrency = :target"
          + " and r.rateDate <= :date"
          + " order by r.rateDate desc limit 1")
  Optional<ExchangeRate> findLatestAtOrBefore(
      @Param("source") String source,
      @Param("target") String target,
      @Param("date") LocalDate date);

  /**
   * 每日任务和补拉写数据（设计 1.2.2 节）：同键（源、目标、日期）覆盖——PostgreSQL 的 {@code INSERT … ON CONFLICT … DO UPDATE}，
   * 冲突时只刷新 {@code rate} 和 {@code updated_at}，原来的 {@code id} 和 {@code created_at} 保留。 批量的写绕过持久化上下文（照
   * {@code JpaTransactions.deleteDeletedBefore} 的先例）： 所在事务里不要把 {@code ExchangeRate} 的聚合当成最新的来读。
   */
  @Modifying
  @Query(
      value =
          "insert into exchange_rates (id, source_currency, target_currency, rate_date, rate, source, created_at, updated_at)"
              + " values (:id, :sourceCurrency, :targetCurrency, :rateDate, :rate, :source, :createdAt, :updatedAt)"
              + " on conflict (source_currency, target_currency, rate_date)"
              + " do update set rate = excluded.rate, updated_at = excluded.updated_at",
      nativeQuery = true)
  void upsert(
      @Param("id") UUID id,
      @Param("sourceCurrency") String sourceCurrency,
      @Param("targetCurrency") String targetCurrency,
      @Param("rateDate") LocalDate rateDate,
      @Param("rate") BigDecimal rate,
      @Param("source") String source,
      @Param("createdAt") Instant createdAt,
      @Param("updatedAt") Instant updatedAt);
}
