package io.github.cwowhappy.familyfinance.ledger.application.dto;

import java.util.UUID;

/**
 * 记住当前选中的账本（FS-ACC-07 第 2 步）接口的响应。
 *
 * @param currentLedgerId 记下的账本的标识
 */
public record CurrentLedgerResponse(UUID currentLedgerId) {}
