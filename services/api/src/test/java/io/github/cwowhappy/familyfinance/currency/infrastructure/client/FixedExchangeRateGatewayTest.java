package io.github.cwowhappy.familyfinance.currency.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.exception.ExchangeRateGatewayException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 固定表的汇率替身（{@link FixedExchangeRateGateway}）。 用例是 CUR-U12，见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 1.2 节。
 *
 * <p>替身不碰网络、不连数据库，对任何日期返回同一个值；数值断言用 {@code isEqualByComparingTo}、 位数用 {@code scale()}——“表[S] ÷
 * 表[Q]”按 6 位 HALF_UP（用例 README 第 1 章的固定表说明）。
 */
class FixedExchangeRateGatewayTest {

  /** CUR-U12 的两个任意日期（2026-12-29 是周二、2027-01-03 是周日——替身对任何日期同一个值）。 */
  private static final LocalDate DATE_1 = LocalDate.of(2026, 12, 29);

  private static final LocalDate DATE_2 = LocalDate.of(2027, 1, 3);

  private final FixedExchangeRateGateway gateway = new FixedExchangeRateGateway();

  @ParameterizedTest(name = "{0} → {1} 等于 {2}")
  @CsvSource(
      textBlock =
          """
          USD, CNY, 7.20
          JPY, CNY, 0.048
          CNY, USD, 0.138889
          USD, EUR, 0.923077
          """)
  @DisplayName("表里的币种对按 表[S] ÷ 表[Q] 推，对任何日期同一个值（CUR-U12）")
  void ratesFollowTheTableForAnyDate(String source, String target, String expectedRate) {
    // CUR-U12（决策 04；设计 5.4 节）：固定表以人民币为基准，任意币种对都从这张表推（人民币是倒数那半边）
    for (LocalDate date : List.of(DATE_1, DATE_2)) {
      List<GatewayRate> rows = gateway.fetch(date, date, source, Set.of(target));
      assertThat(rows).hasSize(1);
      assertThat(rows.get(0).date()).isEqualTo(date);
      assertThat(rows.get(0).base()).isEqualTo(source);
      assertThat(rows.get(0).quote()).isEqualTo(target);
      assertThat(rows.get(0).rate())
          .as("%s → %s 在 %s", source, target, date)
          .isEqualByComparingTo(expectedRate);
      assertThat(rows.get(0).rate().scale()).as("6 位小数").isEqualTo(6);
    }
  }

  @Test
  @DisplayName("表外的币种对抛网关异常（SGD 不在固定表里）（CUR-U12）")
  void unknownCurrencyThrowsGatewayException() {
    // CUR-U12：有一个不在表里的币种（如 SGD）抛网关异常——“取不到汇率”的用例就这么造（设计 5.4 节）
    assertThatThrownBy(() -> gateway.fetch(DATE_1, DATE_1, "SGD", Set.of("CNY")))
        .isInstanceOf(ExchangeRateGatewayException.class);
    assertThatThrownBy(() -> gateway.fetch(DATE_1, DATE_1, "USD", Set.of("SGD")))
        .isInstanceOf(ExchangeRateGatewayException.class);
  }

  @Test
  @DisplayName("相同币种是 1.000000（六位小数的 1）")
  void sameCurrencyIsOne() {
    // 设计 5.4 节：S 和 Q 相同时是 1——cross 对 7.20 ÷ 7.20 给的是 1.000000，就这样
    List<GatewayRate> rows = gateway.fetch(DATE_1, DATE_1, "CNY", Set.of("CNY"));

    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).rate()).isEqualByComparingTo("1");
    assertThat(rows.get(0).rate().scale()).isEqualTo(6);
  }

  @Test
  @DisplayName("区间逐日、每个 quote 一行，按日期升序、同一天按 quotes 的迭代次序")
  void returnsOneRowPerDayPerQuote() {
    // 设计 5.4 节：对区间里的每一天（含两头）、每一个 quote 各返回一行
    List<GatewayRate> rows =
        gateway.fetch(DATE_1, LocalDate.of(2026, 12, 31), "USD", List.of("CNY", "HKD", "EUR"));

    assertThat(rows).hasSize(9);
    assertThat(rows)
        .extracting(GatewayRate::date)
        .containsExactly(
            DATE_1,
            DATE_1,
            DATE_1,
            LocalDate.of(2026, 12, 30),
            LocalDate.of(2026, 12, 30),
            LocalDate.of(2026, 12, 30),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2026, 12, 31));
    assertThat(rows)
        .extracting(GatewayRate::quote)
        .containsExactly("CNY", "HKD", "EUR", "CNY", "HKD", "EUR", "CNY", "HKD", "EUR");
    assertThat(rows.get(0).rate()).isEqualByComparingTo(new BigDecimal("7.20"));
  }

  @Test
  @DisplayName("quotes 为空时返回空列表")
  void emptyQuotesReturnEmptyList() {
    assertThat(gateway.fetch(DATE_1, DATE_1, "USD", Set.of())).isEmpty();
  }
}
