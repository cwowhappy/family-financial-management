package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * 账本列表（设计 2.4 节）：账本列表接口的响应。
 *
 * <p>每个字段都标了必填：它们实际一定出现（currentLedgerId 没记下或访问不了时兜底成个人账本， items 由 toList 收尾）， 契约里不标的话前端生成的类型是可选的。
 *
 * @param currentLedgerId 当前选中的账本；没记下或记下的访问不了时是个人账本（FS-ACC-07 第 2 步）
 * @param items 能访问的账本（自己的加上家庭的），只含状态正常的（GR-02）
 * @param fellBackToPersonal 记下的账本访问不了、这次返回的是个人账本时为真（决策 09），前端据此提示一次
 */
public record LedgerListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID currentLedgerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<LedgerResponse> items,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean fellBackToPersonal) {}
