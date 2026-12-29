package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 汇率端口 {@code ActiveLedgerCurrenciesQuery} 的实现（ {@link ActiveLedgerCurrenciesQueryImpl}）：
 * 各状态正常账本启用的币种（不含该账本的本位币）到要为它取数的本位币集合。 见任务说明“要写的测试”一节（用例是 CUR-U09 的前置端口的形状）。
 *
 * <p>账本聚合用 Mockito 替身（聚合还没有改设置的方法——Task 3 才有 {@code changeSettings}，单元测试里用替身最直接）， 只依赖 {@link
 * LedgerRepository} 的替身，不连数据库。
 */
class ActiveLedgerCurrenciesQueryImplTest {

  private final LedgerRepository ledgers = mock(LedgerRepository.class);

  private ActiveLedgerCurrenciesQueryImpl query;

  @BeforeEach
  void setUp() {
    query = new ActiveLedgerCurrenciesQueryImpl(ledgers);
  }

  @Test
  @DisplayName("两个状态正常的账本启用的币种汇总成 {USD: {CNY}, EUR: {CNY}}，本位币自己不在键里")
  void aggregatesEnabledCurrenciesAcrossActiveLedgers() {
    // 接口在用方（currency）、实现在数据方（ledger）的设计 1.2.5 节：每个不等于本位币的启用币种往 map[code] 里加 base
    Ledger cnyAndUsd = ledgerWith("CNY", Set.of("CNY", "USD"));
    Ledger cnyUsdEur = ledgerWith("CNY", Set.of("CNY", "USD", "EUR"));
    when(ledgers.findAllActive()).thenReturn(List.of(cnyAndUsd, cnyUsdEur));

    Map<String, Set<String>> sourcesToBases = query.activeSourcesToBases();

    assertThat(sourcesToBases).containsOnlyKeys("USD", "EUR");
    assertThat(sourcesToBases.get("USD")).containsExactly("CNY");
    assertThat(sourcesToBases.get("EUR")).containsExactly("CNY");
  }

  @Test
  @DisplayName("没有状态正常的账本时返回空映射")
  void emptyWhenNoActiveLedgers() {
    when(ledgers.findAllActive()).thenReturn(List.of());

    assertThat(query.activeSourcesToBases()).isEmpty();
  }

  /** 造一个替身账本：本位币和启用的币种都按传入的（find 的实现里已过滤状态，聚合的状态不在端口的口径里）。 */
  private static Ledger ledgerWith(String baseCurrency, Set<String> enabledCurrencies) {
    Ledger ledger = mock(Ledger.class);
    when(ledger.getBaseCurrency()).thenReturn(baseCurrency);
    when(ledger.getEnabledCurrencies()).thenReturn(enabledCurrencies);
    return ledger;
  }
}
