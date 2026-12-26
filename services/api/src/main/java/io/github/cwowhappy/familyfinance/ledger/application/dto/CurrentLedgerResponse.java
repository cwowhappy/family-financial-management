package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 记住当前选中的账本（FS-ACC-07 第 2 步）接口的响应。
 *
 * <p>标了必填：它实际一定出现，契约里不标的话前端生成的类型是可选的。
 *
 * @param currentLedgerId 记下的账本的标识
 */
public record CurrentLedgerResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID currentLedgerId) {}
