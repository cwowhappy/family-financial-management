package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 新建账户的请求（FS-ACT-01 输入字段，设计 2.1 节）。缺省值只在新建时有意义， 所以编辑用另一个 {@link UpdateAccountRequest}，不用校验分组。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，ACT-I16）； 条件必填（信用卡的额度、账单日、还款日）由聚合判，缺了归 {@code
 * VALIDATION_FAILED} 的 {@code REQUIRED}（设计 2.3 节）。没有 sortOrder：新建的账户排在最后，排序由应用服务算。
 *
 * @param name 名称，1 到 20 个字，账本内不重名
 * @param type 类型，可空，缺省储蓄卡（由应用服务补）
 * @param currency 币种，可空，缺省账本的本位币；必须是账本启用的币种
 * @param icon 图标（预置图标集里的键），可空，缺省按类型的默认键
 * @param openingBalance 期初余额，可空，缺省 0；可以为负（FS-ACT-02）
 * @param openingDate 期初日期，可空，缺省今天；不晚于今天
 * @param creditLimit 信用卡的额度，大于 0
 * @param statementDay 账单日，1 到 28
 * @param dueDay 还款日，1 到 28（可以和账单日相同，FS-ACT-01 异常第 2 条）
 * @param minPaymentRatio 最低还款额比例，可空，缺省 10%
 */
public record CreateAccountRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 20, message = "名称最多 20 个字") String name,
    AccountType type,
    String currency,
    @Size(max = 64, message = "图标最多 64 个字符") String icon,
    BigDecimal openingBalance,
    LocalDate openingDate,
    @Positive(message = "额度必须大于 0") BigDecimal creditLimit,
    @Min(value = 1, message = "账单日必须在 1 到 28 之间") @Max(value = 28, message = "账单日必须在 1 到 28 之间")
        Integer statementDay,
    @Min(value = 1, message = "还款日必须在 1 到 28 之间") @Max(value = 28, message = "还款日必须在 1 到 28 之间")
        Integer dueDay,
    @DecimalMin(value = "0.000001", message = "最低还款额比例必须大于 0 且不大于 1")
        @DecimalMax(value = "1", message = "最低还款额比例必须大于 0 且不大于 1")
        BigDecimal minPaymentRatio) {}
