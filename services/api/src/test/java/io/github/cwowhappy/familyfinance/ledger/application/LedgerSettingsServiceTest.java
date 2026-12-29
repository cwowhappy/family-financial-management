package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.account.application.AuditLogService;
import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateRefreshService;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.ChangeLedgerSettingsRequest;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrencyUsage;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerSettingsException;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.SetErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账本设置编排（F-005 设计 1.3 节的四步；更正 2：事务边界用 {@code TransactionTemplate} 划， 出网补拉在事务外）。用例是 SET-U05（见
 * features/F-005-multi-currency/test-cases/账本设置.md） 和任务说明补充的几条（字典没有的、缺本位币先于在用、补拉的次数与失败）。
 *
 * <p>权限判定、仓储、字典、在用端口、汇率刷新、审计用 Mockito 的替身；聚合用真实的实例。 事务模板的替身直接执行回调，行为和真事务一致（回调里的仓储调用真实发生）。
 */
class LedgerSettingsServiceTest {

  /** 用例里的 T0：2026-06-01（上海时区的“今天”就是它）。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  private static final UUID USER = UUID.randomUUID();

  private static final UUID FAMILY = UUID.randomUUID();

  private final LedgerAccessService access = mock(LedgerAccessService.class);

  private final LedgerRepository ledgers = mock(LedgerRepository.class);

  private final CurrencyQueryService currencies = mock(CurrencyQueryService.class);

  private final CurrencyUsageQuery currencyUsages = mock(CurrencyUsageQuery.class);

  private final ExchangeRateRefreshService rates = mock(ExchangeRateRefreshService.class);

  private final AuditLogService auditLogs = mock(AuditLogService.class);

  private final TransactionTemplate transactions = mock(TransactionTemplate.class);

  private final Clock clock = Clock.fixed(T0, ZoneOffset.UTC);

  private LedgerSettingsService service;

  @BeforeEach
  void setUp() {
    service =
        new LedgerSettingsService(
            access, ledgers, currencies, currencyUsages, rates, auditLogs, transactions, clock);
    // 事务模板的替身直接执行回调：回调里的锁行、改聚合、保存、审计真实发生
    when(transactions.execute(any()))
        .thenAnswer(invocation ->
            ((TransactionCallback<Ledger>) invocation.getArgument(0)).doInTransaction(null));
    when(ledgers.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    // 字典替身给全部 31 行里的三个代表（核查只需要“在不在”）
    when(currencies.listAll())
        .thenReturn(List.of(currency("CNY"), currency("USD"), currency("EUR"), currency("JPY")));
  }

  @Test
  @DisplayName("停用在用的币种被拒：SET_CURRENCY_IN_USE、明细带在用账户名，聚合没改、仓储没保存（SET-U05）")
  void disablingCurrencyInUseIsRejectedWithAccountNames() {
    // SET-U05（需求 10；设计 1.3 节第 2 步）：P 启用 {CNY,USD}，请求只留 CNY，USD 被“美元现金”在用
    Ledger p = familyLedger("张家");
    p.changeSettings(new LinkedHashSet<>(List.of("CNY", "USD")), T0.plusSeconds(30));
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    when(currencyUsages.usagesBy(eq(p.getId()), anyCollection()))
        .thenReturn(List.of(new CurrencyUsage("USD", List.of("美元现金"))));
    ChangeLedgerSettingsRequest request = new ChangeLedgerSettingsRequest(List.of("CNY"));

    assertThatThrownBy(() -> service.changeSettings(USER, p.getId(), request, null))
        .isInstanceOfSatisfying(
            LedgerSettingsException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(SetErrorCode.SET_CURRENCY_IN_USE);
              assertThat(thrown.getDetails()).hasSize(1);
              assertThat(thrown.getDetails().get(0).field()).isEqualTo("enabledCurrencies");
              assertThat(thrown.getDetails().get(0).code()).isEqualTo("IN_USE");
              assertThat(thrown.getDetails().get(0).message()).contains("USD").contains("美元现金");
            });

    // 停用在用被拒：聚合的 changeSettings 没有被调（启用清单不变）、锁行和保存都没发生
    assertThat(p.getEnabledCurrencies()).containsExactly("CNY", "USD");
    assertThat(p.getUpdatedAt()).isEqualTo(T0.plusSeconds(30));
    verify(ledgers, never()).findForUpdate(any());
    verify(ledgers, never()).save(any());
    verify(auditLogs, never())
        .recordLedgerSettingsChanged(any(), any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("启用了字典里没有的币种：SET_CURRENCY_NOT_FOUND，在用的查询和保存都不发生")
  void currencyOutsideDictionaryIsRejected() {
    // 更正 3：字典里核不到的用 listAll() 核（decimalsOf 的 IllegalStateException 是给装配错误用的），翻成
    // SET_CURRENCY_NOT_FOUND
    Ledger p = familyLedger("张家");
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    ChangeLedgerSettingsRequest request = new ChangeLedgerSettingsRequest(List.of("CNY", "ZZZ"));

    assertThatThrownBy(() -> service.changeSettings(USER, p.getId(), request, null))
        .isInstanceOfSatisfying(
            LedgerSettingsException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(SetErrorCode.SET_CURRENCY_NOT_FOUND));

    verify(currencyUsages, never()).usagesBy(any(), anyCollection());
    verify(ledgers, never()).save(any());
  }

  @Test
  @DisplayName("启用清单缺本位币：SET_BASE_CURRENCY_NOT_ENABLED，先于在用的检查（在用替身会抛错证明没被调）")
  void missingBaseCurrencyIsCheckedBeforeUsage() {
    // 更正 4：检查的次序是 字典 → 本位币在清单里 → 没有账户在用——SET-I04 的第四行（["USD"]）要求报缺本位币，
    // 不能让有人民币账户的账本先报在用；聚合的那一道照旧留着兜底
    Ledger p = familyLedger("张家");
    p.changeSettings(new LinkedHashSet<>(List.of("CNY", "USD")), T0.plusSeconds(30));
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    doThrow(new IllegalStateException("不应查询在用的账户"))
        .when(currencyUsages)
        .usagesBy(eq(p.getId()), anyCollection());
    ChangeLedgerSettingsRequest request = new ChangeLedgerSettingsRequest(List.of("USD"));

    assertThatThrownBy(() -> service.changeSettings(USER, p.getId(), request, null))
        .isInstanceOfSatisfying(
            LedgerSettingsException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(SetErrorCode.SET_BASE_CURRENCY_NOT_ENABLED));
  }

  @Test
  @DisplayName("启用新币种：事务里锁行、改聚合、审计，事务外对每个新启用的币种各补拉一次（区间是今天 − 3 到今天）")
  void refreshesEachNewlyEnabledCurrencyOnceOutsideTheTransaction() {
    // 更正 8：对每个新启用的币种 X 调 refresh(今天 − 3, 今天, X, [本位币])，和每日任务一样的区间；
    // “今天”按 Asia/Shanghai 的 BusinessDates.today(clock)
    Ledger p = familyLedger("张家");
    p.changeSettings(new LinkedHashSet<>(List.of("CNY", "USD")), T0.plusSeconds(30));
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    when(ledgers.findForUpdate(p.getId())).thenReturn(Optional.of(p));
    ChangeLedgerSettingsRequest request =
        new ChangeLedgerSettingsRequest(List.of("CNY", "USD", "EUR", "JPY"));

    LedgerResponse response = service.changeSettings(USER, p.getId(), request, null);

    assertThat(response.enabledCurrencies()).containsExactly("CNY", "EUR", "JPY", "USD");
    verify(rates)
        .refresh(LocalDate.of(2026, 5, 29), LocalDate.of(2026, 6, 1), "EUR", List.of("CNY"));
    verify(rates)
        .refresh(LocalDate.of(2026, 5, 29), LocalDate.of(2026, 6, 1), "JPY", List.of("CNY"));
    // 审计在事务里落（更正 2 的编排）：改前取锁住之后的清单
    verify(auditLogs)
        .recordLedgerSettingsChanged(
            eq(USER),
            eq(p.getId()),
            eq(new LinkedHashSet<>(List.of("CNY", "USD"))),
            any(),
            any(),
            any());
  }

  @Test
  @DisplayName("启用清单没有变化：一次补拉都不发")
  void noRefreshWhenNothingNewlyEnabled() {
    // 更正 8：没有新启用的币种时不发任何请求（连调都不调）
    Ledger p = familyLedger("张家");
    p.changeSettings(new LinkedHashSet<>(List.of("CNY", "USD")), T0.plusSeconds(30));
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    when(ledgers.findForUpdate(p.getId())).thenReturn(Optional.of(p));
    ChangeLedgerSettingsRequest request = new ChangeLedgerSettingsRequest(List.of("USD", "CNY"));

    service.changeSettings(USER, p.getId(), request, null);

    verify(rates, never()).refresh(any(), any(), any(), any());
  }

  @Test
  @DisplayName("补拉抛异常：方法照常返回，保存过的设置不回滚")
  void refreshFailureDoesNotFailTheRequest() {
    // 更正 8（设计 5.5 节）：补拉失败只记 WARN（带币种对和异常对象）、继续下一个，方法不向调用方抛
    Ledger p = familyLedger("张家");
    when(ledgers.findById(p.getId())).thenReturn(Optional.of(p));
    when(ledgers.findForUpdate(p.getId())).thenReturn(Optional.of(p));
    doThrow(new RuntimeException("网关不可用")).when(rates).refresh(any(), any(), eq("EUR"), any());
    ChangeLedgerSettingsRequest request = new ChangeLedgerSettingsRequest(List.of("CNY", "EUR"));

    LedgerResponse response = service.changeSettings(USER, p.getId(), request, null);

    assertThat(response.enabledCurrencies()).containsExactly("CNY", "EUR");
    assertThat(p.getEnabledCurrencies()).containsExactly("CNY", "EUR");
  }

  /** 一本归属家庭的家庭账本（本位币人民币、启用 {CNY}，其余默认）。 */
  private static Ledger familyLedger(String name) {
    return Ledger.createFamily(UUID.randomUUID(), UUID.randomUUID(), FAMILY, name, USER, T0);
  }

  /** 字典替身里的一行（只用到代码）。 */
  private static CurrencyResponse currency(String code) {
    return new CurrencyResponse(code, "名称-" + code, "000", 2, null);
  }
}
