package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 编辑账户的请求（FS-ACT-01 处理逻辑第 3 步，设计 2.1 节）：字段和新建的相同， 但类型、币种、期初余额、期初日期和排序都是必填（不改就传原值）。
 *
 * <p>和新建用两个 DTO、不用校验分组：必填项不同，接口文档里也分得开（计划 Task 5）。 图标可空（为空时按类型取默认的键，聚合的 {@code updateDetails} 负责填）；
 * 信用卡的条款仍然是条件必填，由聚合和 {@code CreditTerms.of} 判。 金额类的字段和新建一样按列的精度用 {@code @Digits} 限位（设计 3.2
 * 节，ACT-I51）。
 *
 * @param name 名称，1 到 20 个字，账本内不重名
 * @param type 类型（要改时必须满足 ACT-R02：有交易时不能换成或换出信用卡）
 * @param currency 币种（要改时必须没有交易，ACT-R01）
 * @param icon 图标（预置图标集里的键），可空，为空时按类型取默认的键
 * @param openingBalance 期初余额，可以为负；整数部分最多 15 位、小数部分最多 4 位（列 {@code numeric(19,4)}）
 * @param openingDate 期初日期，不晚于今天、不晚于最早的一笔交易（FS-ACT-02）
 * @param creditLimit 信用卡的额度，类型是信用卡时必填；整数部分最多 15 位、小数部分最多 4 位（列 {@code numeric(19,4)}）
 * @param statementDay 账单日，类型是信用卡时必填
 * @param dueDay 还款日，类型是信用卡时必填
 * @param minPaymentRatio 最低还款额比例，可空（不填时按缺省的 10%）；小数部分最多 6 位（列 {@code numeric(9,6)}）
 * @param sortOrder 排序
 */
public record UpdateAccountRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 20, message = "名称最多 20 个字") String name,
    @NotNull(message = "类型不能为空") AccountType type,
    @NotNull(message = "币种不能为空") String currency,
    @Size(max = 64, message = "图标最多 64 个字符") String icon,
    // opening_balance 列是 numeric(19,4)：整数部分最多 15 位，小数部分最多 4 位
    @NotNull(message = "期初余额不能为空")
        @Digits(integer = 15, fraction = 4, message = "期初余额的整数部分最多 15 位，小数部分最多 4 位")
        BigDecimal openingBalance,
    @NotNull(message = "期初日期不能为空") LocalDate openingDate,
    // credit_limit 列是 numeric(19,4)：整数部分最多 15 位，小数部分最多 4 位
    @Positive(message = "额度必须大于 0")
        @Digits(integer = 15, fraction = 4, message = "额度的整数部分最多 15 位，小数部分最多 4 位")
        BigDecimal creditLimit,
    @Min(value = 1, message = "账单日必须在 1 到 28 之间") @Max(value = 28, message = "账单日必须在 1 到 28 之间")
        Integer statementDay,
    @Min(value = 1, message = "还款日必须在 1 到 28 之间") @Max(value = 28, message = "还款日必须在 1 到 28 之间")
        Integer dueDay,
    // min_payment_ratio 列是 numeric(9,6)：小数部分最多 6 位；整数位不在这里限（Integer.MAX_VALUE，这一维另有约束管：
    // @DecimalMin/@DecimalMax 已经限了值域，两处都报会出现两条明细）
    @DecimalMin(value = "0.000001", message = "最低还款额比例必须大于 0 且不大于 1")
        @DecimalMax(value = "1", message = "最低还款额比例必须大于 0 且不大于 1")
        @Digits(integer = Integer.MAX_VALUE, fraction = 6, message = "最低还款额比例的小数部分最多 6 位")
        BigDecimal minPaymentRatio,
    @NotNull(message = "排序不能为空") Integer sortOrder) {}
