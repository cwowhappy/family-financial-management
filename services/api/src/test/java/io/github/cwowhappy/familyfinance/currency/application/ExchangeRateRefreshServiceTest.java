package io.github.cwowhappy.familyfinance.currency.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 汇率的更新（{@link ExchangeRateRefreshService}）。 用例是 CUR-U06，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.2 节；另补两条小的：{@code quotes} 为空不发请求、
 * 网关抛异常原样往外抛。
 *
 * <p>网关和仓储都用 Mockito 替身，不碰网络也不连数据库；时间固定在 T0。
 */
class ExchangeRateRefreshServiceTest {

  /** 用例里的“现在”：固定的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  private static final LocalDate FROM = LocalDate.of(2026, 12, 26);

  private static final LocalDate TO = LocalDate.of(2026, 12, 29);

  private final ExchangeRateGateway gateway = mock(ExchangeRateGateway.class);

  private final ExchangeRateRepository rates = mock(ExchangeRateRepository.class);

  private ExchangeRateRefreshService service;

  @BeforeEach
  void setUp() {
    service = new ExchangeRateRefreshService(gateway, rates, Clock.fixed(T0, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("区间逐日 upsert：网关按日期升序返回的每一天写一行，值经 6 位 HALF_UP 舍入（CUR-U06）")
  void refreshUpsertsEveryDayOfTheRangeInOrder() {
    // CUR-U06（需求 14；决策 02；设计 1.2.5、5.1 节）：网关替身按日期升序返回 12-26 到 12-29 四天的行
    // （周末本来就没有行，替身返回的行就是发布的行）；值的位数带 7 位，验证写入前经 ExchangeRateMath 舍入
    when(gateway.fetch(FROM, TO, "USD", Set.of("CNY")))
        .thenReturn(
            List.of(
                new GatewayRate(FROM, "USD", "CNY", new BigDecimal("7.1234567")),
                new GatewayRate(LocalDate.of(2026, 12, 27), "USD", "CNY", new BigDecimal("7.20")),
                new GatewayRate(
                    LocalDate.of(2026, 12, 28), "USD", "CNY", new BigDecimal("6.9000004")),
                new GatewayRate(TO, "USD", "CNY", new BigDecimal("0.0489"))));

    service.refresh(FROM, TO, "USD", Set.of("CNY"));

    ArgumentCaptor<ExchangeRate> captor = ArgumentCaptor.forClass(ExchangeRate.class);
    verify(rates, times(4)).upsert(captor.capture());
    List<ExchangeRate> upserted = captor.getAllValues();
    // 日期按升序、每行的源和目标是网关给的那一对；值是发布值经 6 位 HALF_UP（只去尾不动有效数字）
    assertThat(upserted)
        .extracting(ExchangeRate::getRateDate)
        .containsExactly(FROM, LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 28), TO);
    assertThat(upserted).extracting(ExchangeRate::getSourceCurrency).containsOnly("USD");
    assertThat(upserted).extracting(ExchangeRate::getTargetCurrency).containsOnly("CNY");
    assertThat(upserted.get(0).getRate()).isEqualByComparingTo("7.123457");
    assertThat(upserted.get(1).getRate()).isEqualByComparingTo("7.20");
    assertThat(upserted.get(2).getRate()).isEqualByComparingTo("6.9");
    assertThat(upserted.get(3).getRate()).isEqualByComparingTo("0.0489");
    // 时间从注入的时钟取：创建和修改时间都是 T0，标识非空
    for (ExchangeRate row : upserted) {
      assertThat(row.getCreatedAt()).isEqualTo(T0);
      assertThat(row.getUpdatedAt()).isEqualTo(T0);
      assertThat(row.getId()).isNotNull();
      assertThat(row.getSource()).isEqualTo("AUTO");
    }
  }

  @Test
  @DisplayName("quotes 为空时直接返回，不发请求也不写库")
  void refreshDoesNothingWhenQuotesEmpty() {
    // 设计 1.2.5 节的边界：没有要取的币种对就不发请求
    service.refresh(FROM, TO, "USD", Set.of());

    verifyNoInteractions(gateway);
    verifyNoInteractions(rates);
  }

  @Test
  @DisplayName("网关抛 ExchangeRateGatewayException 时原样往外抛，一行都不写")
  void refreshPropagatesGatewayExceptionWithoutUpserting() {
    // 设计 5.5 节：网关抛的异常由每日任务去记日志，刷新服务不吞、也不写半截
    ExchangeRateGatewayException failure = new ExchangeRateGatewayException("汇率数据源暂时取不到", null);
    when(gateway.fetch(any(), any(), any(), any())).thenThrow(failure);

    assertThatThrownBy(() -> service.refresh(FROM, TO, "USD", Set.of("CNY"))).isSameAs(failure);
    verifyNoInteractions(rates);
  }
}
