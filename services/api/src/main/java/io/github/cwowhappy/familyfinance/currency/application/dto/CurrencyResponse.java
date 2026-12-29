package io.github.cwowhappy.familyfinance.currency.application.dto;

import io.github.cwowhappy.familyfinance.currency.domain.Currency;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 币种（设计 2.1 节的 {@code CurrencyResponse}）：币种清单接口的响应项。 接口层不碰领域对象（代码规范 3.6），字段从字典行抄出来交给
 * Controller；控制器随 F-005 的 Task 7 加。
 *
 * <p>代码、数字码、名称、小数位一定有（列都是 NOT NULL），契约里标必填；符号可空（个别币种没有惯用的符号）。
 *
 * @param code ISO 4217 的三位大写代码
 * @param name 中文名，比如“人民币”
 * @param numericCode ISO 4217 的数字码，三位、可以带前导零（澳元是 036）
 * @param decimals 金额允许的小数位（0 到 4）
 * @param symbol 币种符号，可空
 */
public record CurrencyResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String numericCode,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int decimals,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String symbol) {

  /** 从字典行抄出字段。 */
  public static CurrencyResponse of(Currency currency) {
    return new CurrencyResponse(
        currency.getCode(),
        currency.getName(),
        currency.getNumericCode(),
        currency.getDecimals(),
        currency.getSymbol());
  }
}
