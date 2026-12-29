package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 改账本设置的请求（F-005 设计 2.2 节）：只有 {@code enabledCurrencies}，整体替换—— 请求体没有本位币、名称、图标的字段（设置页不提供这三个入口， 需求第
 * 46 条；多带的字段按 Jackson 3 的默认忽略，SET-I13 钉住）。 重复的代码去重、不报错。
 *
 * <p>空清单在请求对象上拦（{@code @NotEmpty} → 明细 {@code enabledCurrencies}/{@code NOT_EMPTY}，SET-I04 第一行）。
 * 元素的代码格式不在请求对象上拦： 容器元素的约束被 Spring 报成带下标的字段（{@code enabledCurrencies[1]}）， 而用例和明细落位要的是不带下标的 {@code
 * enabledCurrencies}/{@code INVALID_FORMAT}（SET-I04 第二行）， 统一错误响应的映射在 {@code
 * shared}（这次不动），所以这道检查落在账本设置的应用服务里（它抛的 {@code VALIDATION_FAILED} 走同一套 422 的响应）。
 *
 * @param enabledCurrencies 启用的币种的代码，整体替换；至少一个、都是 3 位大写的 ISO 4217 代码
 */
public record ChangeLedgerSettingsRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotEmpty(message = "启用的币种至少要有一个")
        List<String> enabledCurrencies) {}
