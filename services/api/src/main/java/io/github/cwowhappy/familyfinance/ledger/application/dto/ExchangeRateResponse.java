package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.github.cwowhappy.familyfinance.currency.application.ResolvedRate;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 汇率查询的响应（F-005 设计 2.3 节）：某一天“源币种→目标币种”的汇率和它的依据。 取不到汇率是表单的正常分支（需求第 19 条）：仍是 200， {@code basis} 是
 * {@code NONE}、{@code rate} 和 {@code rateDate} 为空，前端提示手动填写。
 *
 * @param requestedDate 请求的日期
 * @param rate 汇率（1 单位源币种等于 rate 单位目标币种），取不到时为空；普通记法、削掉补的零、不带指数
 * @param rateDate 这条汇率实际对应的日期（可能早于请求日期——那天没有发布的行，用了最新一行），取不到时为空
 * @param basis 依据：{@code ON_DATE}、{@code LATEST}、{@code NONE}
 */
public record ExchangeRateResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate requestedDate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal rate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) LocalDate rateDate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExchangeRateBasis basis) {

  /**
   * 从解析结果组装（设计 2.3 节）：取不到时 {@code basis} 是 {@code NONE}、{@code rate} 和 {@code rateDate} 为空；
   * 解析到的依据按取值的名字对应（{@code RateBasis} 的前两个取值和 {@link ExchangeRateBasis} 同名）。
   */
  public static ExchangeRateResponse of(LocalDate requestedDate, Optional<ResolvedRate> resolved) {
    return resolved
        .map(rate ->
            new ExchangeRateResponse(
                requestedDate,
                plainRate(rate.rate()),
                rate.asOfDate(),
                ExchangeRateBasis.valueOf(rate.basis().name())))
        .orElse(new ExchangeRateResponse(requestedDate, null, null, ExchangeRateBasis.NONE));
  }

  /**
   * 汇率字段的削尾零（照记一笔响应的写法）：{@code numeric(24,10)} 的列读出来一律 10 位小数， {@code stripTrailingZeros}
   * 削掉补的零；标度小于 0 时回到 0 位，防 {@code 100.00…0} 被写成 {@code 1E+2} 这样的科学记法。
   */
  private static BigDecimal plainRate(BigDecimal rate) {
    BigDecimal stripped = rate.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }
}
