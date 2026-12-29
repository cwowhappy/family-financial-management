package io.github.cwowhappy.familyfinance.currency.api;

import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.currency.application.dto.CurrencyListResponse;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 币种清单的接口（F-005 设计 2.1 节）：全局字典（不在账本路径下），只要登录、任何登录用户可读，没有业务错误（设计 2.7 节）。
 * 跨站、必须先改密码的过滤照旧拦（安全过滤链对全部接口统一生效）。
 */
@RestController
public class CurrencyController {

  /** 全局的币种字典（设计 2.1 节）。 */
  public static final String PATH_CURRENCIES = "/api/v1/currencies";

  private final CurrencyQueryService currencies;

  public CurrencyController(CurrencyQueryService currencies) {
    this.currencies = currencies;
  }

  /**
   * 币种的清单（CUR-I03）：种子是迁移预置的 31 行，按代码字典序升序。
   *
   * <p>operationId 显式声明：不占“list”这个名字，别的列表接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @return 全部的币种，按代码字典序升序
   */
  @Operation(operationId = "listCurrencies")
  @GetMapping(PATH_CURRENCIES)
  public CurrencyListResponse list() {
    return new CurrencyListResponse(currencies.listAll());
  }
}
