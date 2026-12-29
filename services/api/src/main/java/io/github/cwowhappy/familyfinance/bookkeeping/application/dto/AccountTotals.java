package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 账户的两项合计（FS-ACT-03 处理逻辑第 5 步）：账本里全部账户（含已归档的）的口径， 本位币口径（需求第 44、45 条）——各账户先折算到本位币（按本位币的小数位舍入）再相加。
 * 金额都是十进制的字符串（JsonConfig 的约定），信用卡欠款为负（多缴）时照加（ACT-I06a）。 折算不出来的账户不计入合计，名称进 {@code
 * unconvertedAccountNames}（次序照账户列表，前端注明）。
 *
 * @param cashBalance 现金账户余额的合计（BR-06，本位币）
 * @param creditOutstanding 信用卡欠款的合计（BR-07，本位币）
 * @param unconvertedAccountNames 没有汇率数据、没折算也没计入合计的账户的名称（按账户列表的次序；没有就是空数组）
 */
public record AccountTotals(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal cashBalance,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal creditOutstanding,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> unconvertedAccountNames) {}
