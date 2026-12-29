package io.github.cwowhappy.familyfinance.ledger.api;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerExchangeRateService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.ExchangeRateResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 汇率查询的接口（F-005 设计 2.3 节）：放在账本路径下是因为要先判账本可读（设计 1.8 节）， 权限的判定在 {@code LedgerAccessService}（统一判，403
 * 且不带数据，设计 2.7 节）。 只读接口，跨站不适用；必须先改密码的过滤照旧拦。
 *
 * <p>参数校验的写法照流水的查找（{@code TransactionController}）：日期显式声明 ISO 的 {@code yyyy-MM-dd}， 币种是 3 位大写的 ISO
 * 4217 代码。 约束不满足时 Spring 抛 {@code HandlerMethodValidationException}（这个版本不需要 {@code @Validated}）， 由
 * {@code GlobalExceptionHandler} 转成 422（缺参数是 {@code REQUIRED}、格式不对是 {@code INVALID_FORMAT}）；
 * 取不到汇率不是错误——仍是 200 和 {@code basis: "NONE"}（设计 2.3 节）。
 */
@RestController
public class LedgerExchangeRateController {

  /** 账本下的汇率查询（账本标识在路径里，接口设计 2.1 节）。 */
  public static final String PATH_LEDGER_EXCHANGE_RATES =
      "/api/v1/ledgers/{ledgerId}/exchange-rates";

  /** 币种代码的格式（3 位大写的 ISO 4217 代码，照账本设置的说法）。 */
  private static final String CURRENCY_PATTERN = "[A-Z]{3}";

  private final LedgerExchangeRateService exchangeRates;

  public LedgerExchangeRateController(LedgerExchangeRateService exchangeRates) {
    this.exchangeRates = exchangeRates;
  }

  /**
   * 查某一天的汇率（CUR-I04 到 CUR-I07）：{@code date} 必填，{@code source}、{@code target} 必须都在账本启用的清单里。
   *
   * <p>operationId 显式声明：不占“get”这个名字，别的详情接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param date 汇率的日期
   * @param source 源币种（3 位大写的 ISO 4217 代码）
   * @param target 目标币种（3 位大写的 ISO 4217 代码）
   * @return 汇率和它的依据；取不到时 {@code basis} 是 {@code NONE}、值和日期为空
   */
  @Operation(operationId = "getExchangeRate")
  @ApiResponse(responseCode = "200", description = "汇率和它的依据；取不到时 basis 是 NONE")
  @GetMapping(PATH_LEDGER_EXCHANGE_RATES)
  public ExchangeRateResponse query(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam @Pattern(regexp = CURRENCY_PATTERN, message = "币种必须是 3 位大写的 ISO 4217 代码")
          String source,
      @RequestParam @Pattern(regexp = CURRENCY_PATTERN, message = "币种必须是 3 位大写的 ISO 4217 代码")
          String target) {
    return exchangeRates.query(current.userId(), ledgerId, date, source, target);
  }
}
