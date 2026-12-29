package io.github.cwowhappy.familyfinance.currency.application;

import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyResponse;
import io.github.cwowhappy.familyfinance.currency.domain.CurrencyRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 币种的只读查询（决策 12）：按代码取币种的小数位、按字典序读全量。 记账时金额的小数位不超过它——小数位不在 bookkeeping 里写死，由应用服务从这里取了传给领域服务（设计 1.3
 * 节）； 全量清单供币种清单的接口用（设计 2.1 节，控制器随 F-005 的 Task 7 加）。
 *
 * <p>代码不在表里抛 {@link IllegalStateException}：币种字典由迁移预置（V0017 起是 31 行，决策 11）， 账本启用的币种必然在其中，
 * 查不到是装配或数据的问题，不是用户的业务错误。
 */
@Service
public class CurrencyQueryService {

  private final CurrencyRepository currencies;

  public CurrencyQueryService(CurrencyRepository currencies) {
    this.currencies = currencies;
  }

  /**
   * 取一个币种金额允许的小数位（FS-TXN-01 输入字段“金额”）。
   *
   * @throws IllegalStateException 代码不在 currencies 表里
   */
  public int decimalsOf(String code) {
    return currencies
        .findByCode(code)
        .orElseThrow(() -> new IllegalStateException("币种不在字典里：" + code))
        .getDecimals();
  }

  /** 币种清单（设计 2.1 节），按代码字典序升序：全局字典，任何登录用户可读，无业务错误。 */
  @Transactional(readOnly = true)
  public List<CurrencyResponse> listAll() {
    return currencies.findAll().stream().map(CurrencyResponse::of).toList();
  }
}
