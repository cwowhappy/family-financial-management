package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 记一笔（或编辑流水）的请求（FS-TXN-01、FS-TXN-06 输入字段，设计 2.2 节；F-005 设计 2.4 节）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，TXN-I17、TXN-I63）。 四个引用字段不加 {@code @NotNull}：必填与否取决于类型（转账要
 * {@code fromAccountId}、{@code toAccountId}，收入支出要 {@code accountId}、{@code categoryId}）， 由应用服务判，缺了归
 * {@code VALIDATION_FAILED} 的 {@code REQUIRED}、多带类型用不到的归 {@code UNEXPECTED}（设计 2.2 节的字段集、2.3 节）。金额用
 * {@code BigDecimal} 接收， JSON 里字符串和数字两种形式都接受（接口设计 2.2 节第 6 条）。类型不能改由聚合的 {@code change} 拦（TXN-R03）。
 *
 * <p>F-005 的七个新字段（设计 2.4 节的表）全部可空，语义照 {@code memberProfileId} 的先例—— 该带的没带是 {@code REQUIRED}，不该带的带了是
 * {@code UNEXPECTED}（由应用服务按“新建还是编辑”“币种和账户是否相同”判）； 汇率不加 {@code @Positive}：不是正数的汇率要走到领域兜底（ {@code
 * TXN_EXCHANGE_RATE_INVALID}）。跨币种转账的 {@code toAmount}、{@code conversionRate} 只在两个账户币种不同的转账上认。
 *
 * @param type 交易的类型（收入、支出、转账）
 * @param amount 金额，大于 0；整数部分最多 15 位（列 {@code numeric(19,4)}），小数位不超过币种的规定（后者由领域服务按币种字典核，决策 12）
 * @param accountId 资金账户：收入的收款账户、支出的付款账户、转账的转出账户（转账的 fromAccountId 同义，字段名照设计 2.2 节）
 * @param fromAccountId 转账的转出账户
 * @param toAccountId 转账的转入账户
 * @param categoryId 分类：收入只能选收入类，支出只能选支出类（TXN-R02）
 * @param memberProfileId 成员档案（家庭账本里的流水记的成员，F-004 设计 2.4 节）：可空——必填与否取决于账本的类型， 由应用服务判（缺了或多了归 {@code
 *     VALIDATION_FAILED} 的 {@code REQUIRED}、{@code UNEXPECTED}）；转账的请求不带它
 * @param transactionDate 交易日期，不晚于今天（账本时区），不早于账户的期初日期
 * @param note 备注，最长 200 字
 * @param currency 交易的币种（ISO 4217 的三位大写代码）：缺省账户币种；必须等于账户币种，或者是本账本启用的币种， 否则 {@code VALIDATION_FAILED}
 *     （明细 {@code currency}）
 * @param exchangeRate 手动汇率（外币消费是原币→账户币种）：大于 0、最多 6 位小数（需求 40）；带了按手动处理（来源 {@code MANUAL}）
 * @param settledAmount 实际扣款金额（账户的币种）：外币消费必填（缺了 {@code REQUIRED}）、大于 0；实扣默认是原币金额 × 汇率，可改
 * @param recordFee 把差额记一笔手续费（只对外币消费的新建有意义；差额 ≤ 0 时带了是 {@code VALIDATION_FAILED} 明细 {@code
 *     recordFee}； 编辑带了是 {@code UNEXPECTED}——手续费是独立的一笔，可以单独修改和删除）
 * @param restoreAutoRate 恢复自动汇率（F-005 设计 1.4.6 节）：编辑外币交易时带了它，汇率换回交易日期的自动值、实扣金额回到默认值、来源改 {@code
 *     AUTO}
 * @param toAmount 跨币种转账的转入金额（转入账户的币种，需求 31）：用户没给时服务端按“转出金额 × 汇率”算并按转入币种的小数位 {@code HALF_UP}
 *     舍入后落库，给了就按给的存（小数位按转入币种核）；只有两个账户币种不同的转账认
 * @param conversionRate 跨币种转账的转出币种→转入币种的汇率（表单上那条，需求 31）：两个账户币种不同时可带；和 {@code toAmount}
 *     都给时以转入金额为准、汇率被反算覆盖；转账的请求带了 {@code exchangeRate} 是 {@code UNEXPECTED}（那条汇率是“转出币种→本位币”，不是表单上这条）
 */
public record RecordTransactionRequest(
    @NotNull(message = "交易类型必须提供") TransactionType type,
    // amount 列是 numeric(19,4)：只限整数部分最多 15 位（fraction 不在这里限，Integer.MAX_VALUE——
    // 小数位这一维另有约束管：归领域服务按币种的小数位核，超了是 TXN_AMOUNT_SCALE_EXCEEDED，不能变成 DIGITS）
    @NotNull(message = "金额必须提供")
        @Positive(message = "金额必须大于 0")
        @Digits(integer = 15, fraction = Integer.MAX_VALUE, message = "金额的整数部分最多 15 位")
        BigDecimal amount,
    UUID accountId,
    UUID fromAccountId,
    UUID toAccountId,
    UUID categoryId,
    UUID memberProfileId,
    @NotNull(message = "交易日期必须提供") LocalDate transactionDate,
    @Size(max = 200, message = "备注最多 200 个字") String note,
    @Pattern(regexp = "[A-Z]{3}", message = "币种必须是 3 位大写的 ISO 4217 代码") String currency,
    // 不加 @Positive：不是正数的汇率要走到领域兜底（TXN_EXCHANGE_RATE_INVALID）
    @Digits(integer = 14, fraction = 6, message = "汇率最多 6 位小数") BigDecimal exchangeRate,
    @Positive(message = "实际扣款金额必须大于 0")
        @Digits(integer = 15, fraction = Integer.MAX_VALUE, message = "实际扣款金额的整数部分最多 15 位")
        BigDecimal settledAmount,
    Boolean recordFee,
    Boolean restoreAutoRate,
    // toAmount 照 settledAmount 的写法；conversionRate 照 exchangeRate 的写法（不加 @Positive，
    // 不是正数的汇率由领域兜底 TXN_EXCHANGE_RATE_INVALID 拦）
    @Positive(message = "转入金额必须大于 0")
        @Digits(integer = 15, fraction = Integer.MAX_VALUE, message = "转入金额的整数部分最多 15 位")
        BigDecimal toAmount,
    @Digits(integer = 14, fraction = 6, message = "汇率最多 6 位小数") BigDecimal conversionRate) {}
