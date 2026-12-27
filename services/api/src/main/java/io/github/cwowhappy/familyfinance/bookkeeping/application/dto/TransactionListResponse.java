package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 流水的列表（设计 2.3 节；接口设计 3.1 节）：一页交易、总数和收支合计，{@code page}、{@code pageSize} 照请求的值回， {@code total}
 * 是按同样条件（不含已删除、带同样的筛选条件）算出的总数， {@code incomeTotal}、{@code expenseTotal} 按同一组条件算出的本位币金额合计（决策 02）——
 * 全部符合条件的结果，不是当前页；转账不计，没有符合条件的行时是 {@code "0.00"}。金额按接口的约定输出成字符串。
 *
 * @param items 这一页的交易，按交易日期倒序、记账时间倒序、标识倒序排好
 * @param page 第几页，从 1 起（接口的口径；仓储里是从 0 起的）
 * @param pageSize 每页几条
 * @param total 符合条件的总笔数
 * @param incomeTotal 收入合计（本位币金额，两位小数）
 * @param expenseTotal 支出合计（本位币金额，两位小数）
 */
public record TransactionListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<TransactionResponse> items,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int page,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int pageSize,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long total,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal incomeTotal,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal expenseTotal) {}
