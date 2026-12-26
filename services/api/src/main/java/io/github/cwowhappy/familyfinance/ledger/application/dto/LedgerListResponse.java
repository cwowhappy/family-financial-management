package io.github.cwowhappy.familyfinance.ledger.application.dto;

import java.util.List;
import java.util.UUID;

/**
 * 账本列表（设计 2.2 节）：账本列表接口的响应。
 *
 * @param currentLedgerId 当前选中的账本；没记下或记下的访问不了时是个人账本（FS-ACC-07 第 2 步）
 * @param items 自己的账本，只含状态正常的（GR-02）
 */
public record LedgerListResponse(UUID currentLedgerId, List<LedgerResponse> items) {}
