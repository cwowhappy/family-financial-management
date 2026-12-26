package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * 账本列表（设计 2.2 节）：账本列表接口的响应。
 *
 * <p>每个字段都标了必填：它们实际一定出现（currentLedgerId 没记下或访问不了时兜底成个人账本， items 由 toList 收尾）， 契约里不标的话前端生成的类型是可选的。
 *
 * @param currentLedgerId 当前选中的账本；没记下或记下的访问不了时是个人账本（FS-ACC-07 第 2 步）
 * @param items 自己的账本，只含状态正常的（GR-02）
 */
public record LedgerListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID currentLedgerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<LedgerResponse> items) {}
