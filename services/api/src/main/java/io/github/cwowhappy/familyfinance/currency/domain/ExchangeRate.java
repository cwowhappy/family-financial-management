package io.github.cwowhappy.familyfinance.currency.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * 汇率：一个币种对上一天的自动汇率（F-005 新增的 {@code exchange_rates} 表，设计 1.2.2 节）。 全局的字典聚合（总体架构 3.5 节 {@code
 * currency} 一行），不带账本的归属，全体账本共用。
 *
 * <p>方向语义（决策 01）：1 单位源币种等于 {@code rate} 单位目标币种，和交易上 {@code exchange_rate}
 * 列的既有语义一致；发布值本身照存，不取倒数。只存自动来源的行（ {@code source} 恒为 {@code AUTO}， 数据库的 {@code
 * ck_exchange_rates_source} 兜底）：手动的汇率只在交易上（数据模型 3.4 节第 4 条、BR-14）。
 *
 * <p>同一个币种对同一天只有一行（{@code ux_exchange_rates_pair_date}）：迟发布的汇率和补拉由仓储的 {@code upsert} 同键覆盖。汇率必须大于 0（
 * {@code ck_exchange_rates_rate} 兜底）；“最多 6 位小数”由写入前的 {@code ExchangeRateMath.round}
 * 保证，列上的标度条件防不了（V0010 的 {@code exchange_rate} 列踩过的坑）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值；时间由调用方传入（工厂方法带 {@code now}）， 聚合里不存时钟。这个聚合没有“保存”的入口： 读走
 * JPA，写绕过持久化上下文（仓储的 {@code upsert} 用原生 SQL 的 {@code INSERT … ON CONFLICT … DO UPDATE}，
 * 冲突时原来的标识和创建时间保留）， 所以也没有“是否已保存”的标记。
 */
@Entity
@Table(name = "exchange_rates")
public class ExchangeRate {

  @Id private UUID id;

  /** 源币种，外键到 currencies.code（设计 3.2 节）。 */
  @Column(name = "source_currency", length = 3, nullable = false)
  private String sourceCurrency;

  /** 目标币种，外键到 currencies.code（设计 3.2 节）；M1 里是账本的本位币。 */
  @Column(name = "target_currency", length = 3, nullable = false)
  private String targetCurrency;

  /** 汇率日期：这条汇率对应的那一天（数据源按天发布，周末没有新发布的行）。 */
  @Column(name = "rate_date", nullable = false)
  private LocalDate rateDate;

  /** 汇率值：1 单位源币种等于 rate 单位目标币种（决策 01）。 */
  @Column(name = "rate", nullable = false, precision = 24, scale = 10)
  private BigDecimal rate;

  /** 来源：这个表里只会是 {@code AUTO}（只存自动来源的行，设计 3.2 节的 CHECK）。 */
  @Column(name = "source", nullable = false)
  private String source;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected ExchangeRate() {}

  /**
   * 一天的自动汇率（设计 1.2.2 节）：来源恒为 {@code AUTO}，创建时间和修改时间都取传入的时刻。
   *
   * @param id 汇率行的标识，由应用生成（决策 13）
   * @param sourceCurrency 源币种
   * @param targetCurrency 目标币种（M1 里是账本的本位币）
   * @param rateDate 汇率日期
   * @param rate 汇率值，大于 0，写入前先经 {@code ExchangeRateMath.round} 舍到最多 6 位小数
   * @param now 当前的时刻，创建时间和修改时间都取它
   */
  public static ExchangeRate of(
      UUID id,
      String sourceCurrency,
      String targetCurrency,
      LocalDate rateDate,
      BigDecimal rate,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(sourceCurrency, "源币种不能为空");
    Objects.requireNonNull(targetCurrency, "目标币种不能为空");
    Objects.requireNonNull(rateDate, "汇率日期不能为空");
    Objects.requireNonNull(rate, "汇率值不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    ExchangeRate exchangeRate = new ExchangeRate();
    exchangeRate.id = id;
    exchangeRate.sourceCurrency = sourceCurrency;
    exchangeRate.targetCurrency = targetCurrency;
    exchangeRate.rateDate = rateDate;
    exchangeRate.rate = rate;
    exchangeRate.source = "AUTO";
    exchangeRate.createdAt = now;
    exchangeRate.updatedAt = now;
    return exchangeRate;
  }

  public UUID getId() {
    return id;
  }

  public String getSourceCurrency() {
    return sourceCurrency;
  }

  public String getTargetCurrency() {
    return targetCurrency;
  }

  public LocalDate getRateDate() {
    return rateDate;
  }

  public BigDecimal getRate() {
    return rate;
  }

  /** 来源：这个表里只会是 {@code AUTO}。 */
  public String getSource() {
    return source;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
