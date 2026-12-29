package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 账户的列表（设计 2.1 节）：items 按 includeArchived 决定含不含已归档的； 两项合计是账本里全部账户（含已归档）的口径——现金账户余额的合计、信用卡欠款的合计
 * （FS-ACT-03 处理逻辑第 5 步），都是十进制的字符串。合计是本位币的口径（各账户的余额先按汇率折算再相加，折不出来的不计入、 名称列在 {@link
 * AccountTotals#unconvertedAccountNames()}，F-005 设计 1.4.4 节）。
 *
 * @param items 账户，按 sortOrder 升序、创建时间升序
 * @param totals 全部账户的两项合计（本位币）
 */
public record AccountListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<AccountResponse> items,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountTotals totals) {}
