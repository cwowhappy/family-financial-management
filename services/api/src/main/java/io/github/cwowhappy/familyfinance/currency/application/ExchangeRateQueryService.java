package io.github.cwowhappy.familyfinance.currency.application;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.currency.domain.service.ExchangeRateMath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 按日期取汇率和交叉汇率的查询（设计 1.2.3 节）。汇率表的口径（决策 01）是 “源币种→本位币”的发布值，一条 {@link
 * ExchangeRateRepository#findLatestAtOrBefore} 实现三段规则（GR-14、GR-15）：
 * 有那天的用那天的；没有且不早于最新用最新的；更早的返回空。交叉汇率在这里拼： 两腿各自到本位币、相除经 {@link ExchangeRateMath}（6 位
 * HALF_UP），生效日期取两腿里较早的那天。
 *
 * <p>同币种的分支不查表（{@code exchange_rates} 里不会有（币种，币种）的行，查了必空）， 直接返回 1、生效日期是请求日期；取不到汇率用空的 {@code
 * Optional} 表示（接口层到 Task 7 才翻译成 {@code basis: "NONE"}），不在这里造“没有”的假值。
 */
@Service
public class ExchangeRateQueryService {

  private final ExchangeRateRepository rates;

  public ExchangeRateQueryService(ExchangeRateRepository rates) {
    this.rates = rates;
  }

  /** 币种到本位币：同币种直接返回 1、asOfDate 是请求日期（不查表）；否则有那天的用那天的、 没有且不早于最新用最新的、更早的返回空。 */
  @Transactional(readOnly = true)
  public Optional<ResolvedRate> rateToBase(String currency, String base, LocalDate date) {
    return leg(currency, base, date);
  }

  /** 任意两币种：相同是 1（零查询）；否则经本位币推导（交叉，决策 01），两腿各按 {@link #rateToBase} 的规则解析，任一腿取不到整体取不到。 */
  @Transactional(readOnly = true)
  public Optional<ResolvedRate> rate(String source, String target, String base, LocalDate date) {
    if (source.equals(target)) {
      return Optional.of(new ResolvedRate(BigDecimal.ONE, date, RateBasis.ON_DATE));
    }
    // 两腿各解析一次（腿是同币种时走同币种的分支——它等于 base 时 leg 返回 1）
    Optional<ResolvedRate> sourceLeg = leg(source, base, date);
    Optional<ResolvedRate> targetLeg = leg(target, base, date);
    if (sourceLeg.isEmpty() || targetLeg.isEmpty()) {
      return Optional.empty();
    }
    ResolvedRate from = sourceLeg.get();
    ResolvedRate to = targetLeg.get();
    // 生效日期取两腿里较早的那天；两腿都是“那天有”才是 ON_DATE
    LocalDate asOfDate = from.asOfDate().isBefore(to.asOfDate()) ? from.asOfDate() : to.asOfDate();
    RateBasis basis =
        from.basis() == RateBasis.ON_DATE && to.basis() == RateBasis.ON_DATE
            ? RateBasis.ON_DATE
            : RateBasis.LATEST;
    return Optional.of(
        new ResolvedRate(ExchangeRateMath.cross(from.rate(), to.rate()), asOfDate, basis));
  }

  /** 一条腿（源腿、目标腿同一套规则，同币种的分支在内）：同币种是 1，否则查表。 */
  private Optional<ResolvedRate> leg(String currency, String base, LocalDate date) {
    if (currency.equals(base)) {
      return Optional.of(new ResolvedRate(BigDecimal.ONE, date, RateBasis.ON_DATE));
    }
    return rates.findLatestAtOrBefore(currency, base, date).map(row -> resolvedRateOf(row, date));
  }

  /** 查到的行按三段规则定依据：行日期等于请求日期是 ON_DATE，早于是 LATEST。 */
  private static ResolvedRate resolvedRateOf(ExchangeRate row, LocalDate date) {
    return new ResolvedRate(
        row.getRate(),
        row.getRateDate(),
        row.getRateDate().equals(date) ? RateBasis.ON_DATE : RateBasis.LATEST);
  }
}
