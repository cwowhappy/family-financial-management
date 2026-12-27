package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 分类的列表（设计 2.2 节）：记账表单的分类选项，只有没有隐藏的， 收入在前、支出在后，同一类型里按 {@code sortOrder}（排序在仓储里定）。
 *
 * @param items 分类，按类型和排序排好
 */
public record CategoryListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<CategoryResponse> items) {}
