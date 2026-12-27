package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 标签的列表（设计 2.2 节）：一个账本的全部标签，按名称排（顺序在仓储里定）。
 *
 * @param items 标签，按名称排好
 */
public record TagListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<TagResponse> items) {}
