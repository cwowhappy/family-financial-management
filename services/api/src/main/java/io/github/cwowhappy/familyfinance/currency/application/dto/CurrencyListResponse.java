package io.github.cwowhappy.familyfinance.currency.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 币种的清单（F-005 设计 2.1 节）：币种清单接口的响应。 全局字典（不在账本路径下），按代码字典序（{@link
 * io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService#listAll} 的口径）。
 *
 * @param items 全部的币种，按代码字典序升序
 */
public record CurrencyListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<CurrencyResponse> items) {}
