package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.currency.application.ExchangeRateQueryService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.ExchangeRateResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerSettingsException;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.SetErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 汇率查询的应用服务（F-005 设计 2.3 节）：查某一天“源币种→目标币种”的汇率。 编排在应用层（业务规则不进接口层）： 先判账本可读（家庭账本的可读角色含成员，设计 2.7
 * 节），再核两个币种在账本启用的清单里（不在是 {@code SET_CURRENCY_NOT_FOUND}， 复用账本设置的错误码——设计 2.6 节不启用 {@code CUR_}），然后交给
 * {@code currency} 模块的 {@link ExchangeRateQueryService} 按日期解析（三段规则、同币种、交叉都是它的口径）。
 *
 * <p>汇率数据是全局字典（不分账本）：账本的启用清单只是“这个账本允许查哪些币种对”的过滤， 不影响数据本身。
 */
@Service
public class LedgerExchangeRateService {

  private final LedgerAccessService ledgerAccess;

  private final LedgerService ledgerService;

  private final ExchangeRateQueryService exchangeRates;

  public LedgerExchangeRateService(
      LedgerAccessService ledgerAccess,
      LedgerService ledgerService,
      ExchangeRateQueryService exchangeRates) {
    this.ledgerAccess = ledgerAccess;
    this.ledgerService = ledgerService;
    this.exchangeRates = exchangeRates;
  }

  /**
   * 查某一天“源币种→目标币种”的汇率（设计 2.3 节）：先判账本可读，再核两个币种在账本启用的清单里，再按日期取。 目标币种传账本的本位币——M1 的账本固定人民币做本位币（决策
   * 07），汇率表存的就是“源币种→本位币”的发布值（决策 01）。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 账本的标识，从路径里取
   * @param date 汇率的日期（请求参数）
   * @param source 源币种（请求参数）
   * @param target 目标币种（请求参数）
   * @return 汇率和它的依据；取不到时 {@code basis} 是 {@code NONE}、值和日期为空（仍是 200，设计 2.3 节）
   */
  @Transactional(readOnly = true)
  public ExchangeRateResponse query(
      UUID userId, UUID ledgerId, LocalDate date, String source, String target) {
    ledgerAccess.requireRead(userId, ledgerId);
    LedgerResponse ledger = ledgerService.getLedger(ledgerId);
    checkEnabled(ledger.enabledCurrencies(), source);
    checkEnabled(ledger.enabledCurrencies(), target);
    return ExchangeRateResponse.of(
        date, exchangeRates.rate(source, target, ledger.baseCurrency(), date));
  }

  /** 币种不在这个账本启用的清单里（设计 2.3 节）：source、target 各核一次，先命中先抛。 */
  private static void checkEnabled(List<String> enabled, String code) {
    if (!enabled.contains(code)) {
      throw new LedgerSettingsException(SetErrorCode.SET_CURRENCY_NOT_FOUND, "币种不在这个账本启用的币种里");
    }
  }
}
