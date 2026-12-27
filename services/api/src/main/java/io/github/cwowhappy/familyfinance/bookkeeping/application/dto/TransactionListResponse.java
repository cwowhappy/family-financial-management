package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 流水的列表（设计 2.2 节；接口设计 3.1 节）：一页交易和总数，{@code page}、{@code pageSize} 照请求的值回， {@code total}
 * 是按同样条件（不含已删除、带同样的账户筛选）算出的总数。
 *
 * @param items 这一页的交易，按交易日期倒序、记账时间倒序、标识倒序排好
 * @param page 第几页，从 1 起（接口的口径；仓储里是从 0 起的）
 * @param pageSize 每页几条
 * @param total 符合条件的总笔数
 */
public record TransactionListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<TransactionResponse> items,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int page,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int pageSize,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long total) {}
