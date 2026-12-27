package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * 账户的两项合计（FS-ACT-03 处理逻辑第 5 步）：账本里全部账户（含已归档的）的口径。 金额都是十进制的字符串（JsonConfig
 * 的约定），信用卡欠款为负（多缴）时照加（ACT-I06a）。
 *
 * @param cashBalance 现金账户余额的合计（BR-06）
 * @param creditOutstanding 信用卡欠款的合计（BR-07）
 */
public record AccountTotals(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal cashBalance,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal creditOutstanding) {}
