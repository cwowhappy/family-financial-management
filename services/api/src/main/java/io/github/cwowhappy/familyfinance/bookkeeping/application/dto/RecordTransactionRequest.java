package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 记一笔（或编辑流水）的请求（FS-TXN-01、FS-TXN-06 输入字段，设计 2.2 节）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，TXN-I17、TXN-I63）。 四个引用字段不加 {@code @NotNull}：必填与否取决于类型（转账要
 * {@code fromAccountId}、{@code toAccountId}，收入支出要 {@code accountId}、{@code categoryId}）， 由应用服务判，缺了归
 * {@code VALIDATION_FAILED} 的 {@code REQUIRED}、多带类型用不到的归 {@code UNEXPECTED}（设计 2.2 节的字段集、2.3 节）。金额用
 * {@code BigDecimal} 接收， JSON 里字符串和数字两种形式都接受（接口设计 2.2 节第 6 条）。类型不能改由聚合的 {@code change} 拦（TXN-R03）。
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
    @Size(max = 200, message = "备注最多 200 个字") String note) {}
