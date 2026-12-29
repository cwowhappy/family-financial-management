package io.github.cwowhappy.familyfinance.currency.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 按日期取汇率和交叉汇率的查询（{@link ExchangeRateQueryService}）。 用例是 CUR-U02、CUR-U04、CUR-U05，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.1 节。
 *
 * <p>仓储用 Mockito 替身，不连数据库；时间固定在 T0（2026-12-29T01:00:00Z，上海时间 09:00）。 金额和汇率的比较用 {@code
 * isEqualByComparingTo}（代码规范 2.2）。
 */
class ExchangeRateQueryServiceTest {

  /** 用例里的“现在”：固定的时刻（2026-12-29 是周二，“今天”就是 2026-12-29）。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  private static final LocalDate DATE = LocalDate.of(2026, 12, 29);

  private final ExchangeRateRepository rates = mock(ExchangeRateRepository.class);

  private ExchangeRateQueryService service;

  @BeforeEach
  void setUp() {
    service = new ExchangeRateQueryService(rates);
  }

  @Test
  @DisplayName("交叉汇率：相除取两腿里较早的生效日期；任一腿取不到整体取不到；同币种返回 1 且零查询（CUR-U02）")
  void crossRateDividesLegsAndEmptyLegEmptiesResult() {
    // CUR-U02（需求 18、22；决策 01；设计 1.2.3 节）：仓储替身里 USD→CNY 7.20、HKD→CNY 0.92（都是 12-29），SGD→CNY 没有
    when(rates.findLatestAtOrBefore("USD", "CNY", DATE))
        .thenReturn(Optional.of(rateRow("USD", "CNY", DATE, "7.20")));
    when(rates.findLatestAtOrBefore("HKD", "CNY", DATE))
        .thenReturn(Optional.of(rateRow("HKD", "CNY", DATE, "0.92")));
    when(rates.findLatestAtOrBefore("SGD", "CNY", DATE)).thenReturn(Optional.empty());

    // 7.20 ÷ 0.92 = 7.8260869…→ 6 位 HALF_UP 是 7.826087；两腿都是 12-29，生效日期取较早的那天
    Optional<ResolvedRate> cross = service.rate("USD", "HKD", "CNY", DATE);
    assertThat(cross).isPresent();
    assertThat(cross.get().rate()).isEqualByComparingTo("7.826087");
    assertThat(cross.get().asOfDate()).isEqualTo(DATE);
    assertThat(cross.get().basis()).isEqualTo(RateBasis.ON_DATE);

    // 任一腿解析不到整体取不到
    assertThat(service.rate("USD", "SGD", "CNY", DATE)).isEmpty();

    // 同币种返回 1、asOfDate 是请求日期、仓储零次调用（同币种不查表，重点关注的第 11 条）
    Optional<ResolvedRate> same = service.rate("USD", "USD", "CNY", DATE);
    assertThat(same).isPresent();
    assertThat(same.get().rate()).isEqualByComparingTo("1");
    assertThat(same.get().asOfDate()).isEqualTo(DATE);
    assertThat(same.get().basis()).isEqualTo(RateBasis.ON_DATE);
    verify(rates, never()).findLatestAtOrBefore(eq("USD"), eq("USD"), any());
  }

  @Test
  @DisplayName("币种到本位币：同币种直接返回 1、asOfDate 是请求日期、不查表（CUR-U04）")
  void rateToBaseReturnsOneForSameCurrencyWithoutQuery() {
    // CUR-U04（需求 18、21、45；设计 1.2.3 节）：exchange_rates 不会有（币种，币种）的行，查了必空
    Optional<ResolvedRate> cny = service.rateToBase("CNY", "CNY", DATE);
    assertThat(cny).isPresent();
    assertThat(cny.get().rate()).isEqualByComparingTo("1");
    assertThat(cny.get().asOfDate()).isEqualTo(DATE);
    assertThat(cny.get().basis()).isEqualTo(RateBasis.ON_DATE);
    verify(rates, never()).findLatestAtOrBefore(eq("CNY"), eq("CNY"), any());

    Optional<ResolvedRate> usd = service.rateToBase("USD", "USD", DATE);
    assertThat(usd).isPresent();
    assertThat(usd.get().rate()).isEqualByComparingTo("1");
    assertThat(usd.get().asOfDate()).isEqualTo(DATE);
    assertThat(usd.get().basis()).isEqualTo(RateBasis.ON_DATE);
    verify(rates, never()).findLatestAtOrBefore(eq("USD"), eq("USD"), any());
  }

  @Test
  @DisplayName("三段规则：有那天的用那天的、缺失用最新的、早于最早和完全没有都返回空（CUR-U05）")
  void threeSegmentRuleTable() {
    // CUR-U05（需求 18；GR-14、GR-15；设计 1.2.3 节）：一条 findLatestAtOrBefore 实现三段规则
    record Scenario(
        String description,
        LocalDate rowDate,
        String rowRate,
        LocalDate requestDate,
        String expectedRate,
        LocalDate expectedAsOfDate,
        RateBasis expectedBasis,
        boolean expectEmpty) {

      String describe() {
        return description;
      }
    }
    List<Scenario> scenarios =
        List.of(
            new Scenario("那天的行", DATE, "7.20", DATE, "7.20", DATE, RateBasis.ON_DATE, false),
            new Scenario(
                "最新是 12-25 而请求 12-28",
                LocalDate.of(2026, 12, 25),
                "7.005",
                LocalDate.of(2026, 12, 28),
                "7.005",
                LocalDate.of(2026, 12, 25),
                RateBasis.LATEST,
                false),
            new Scenario(
                // 前置是“最新（也是最早）一条在 12-25”而请求 12-20：不晚于 12-20 的行一条都没有，仓储返回空
                "请求 12-20 早于最早一条 12-25",
                null,
                null,
                LocalDate.of(2026, 12, 20),
                null,
                null,
                null,
                true),
            new Scenario("完全没有行", null, null, DATE, null, null, null, true));

    for (Scenario scenario : scenarios) {
      if (scenario.rowDate() == null) {
        when(rates.findLatestAtOrBefore("USD", "CNY", scenario.requestDate()))
            .thenReturn(Optional.empty());
      } else {
        when(rates.findLatestAtOrBefore("USD", "CNY", scenario.requestDate()))
            .thenReturn(Optional.of(rateRow("USD", "CNY", scenario.rowDate(), scenario.rowRate())));
      }

      Optional<ResolvedRate> resolved = service.rateToBase("USD", "CNY", scenario.requestDate());
      assertThat(resolved.isEmpty()).as(scenario.describe()).isEqualTo(scenario.expectEmpty());
      if (!scenario.expectEmpty()) {
        assertThat(resolved.get().rate())
            .as(scenario.describe())
            .isEqualByComparingTo(scenario.expectedRate());
        assertThat(resolved.get().asOfDate())
            .as(scenario.describe())
            .isEqualTo(scenario.expectedAsOfDate());
        assertThat(resolved.get().basis())
            .as(scenario.describe())
            .isEqualTo(scenario.expectedBasis());
      }
    }
  }

  /** 造一行汇率替身要返回的聚合（来源恒为 AUTO）。 */
  private static ExchangeRate rateRow(
      String sourceCurrency, String targetCurrency, LocalDate rateDate, String rate) {
    return ExchangeRate.of(
        UuidV7Generator.next(T0),
        sourceCurrency,
        targetCurrency,
        rateDate,
        new BigDecimal(rate),
        T0);
  }
}
