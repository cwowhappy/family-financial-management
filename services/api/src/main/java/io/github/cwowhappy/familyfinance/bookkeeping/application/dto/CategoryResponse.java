package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 分类（设计 2.1 节）：分类列表接口的响应项。接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：键实际一定出现（可空的另标 {@code nullable = true}，照 AccountResponse 的写法）。
 * 预置分类（从种子行复制）都是一级分类、没有图标， {@code parentId}、{@code icon} 在那类上是 null。
 *
 * @param id 分类的标识
 * @param type 类型（收入、支出）
 * @param parentId 父分类，一级分类为 null
 * @param name 名称
 * @param icon 图标（预置图标集里的键），复制预置分类时为 null
 * @param isPassiveIncome 是否标记为被动收入
 * @param isPrincipalFlow 是否标记为本金往来
 * @param sortOrder 排序（同一账本、同一类型、同一父分类里从 1 起）
 * @param status 状态（正常、已隐藏；隐藏后不出现在记账的分类选择里，FS-TXN-02 处理逻辑第 4 步）
 * @param isPreset 是否预置的（从种子行复制），用户自己建的为假
 */
public record CategoryResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CategoryType type,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID parentId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String icon,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isPassiveIncome,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isPrincipalFlow,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int sortOrder,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CategoryStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isPreset) {

  /** 从聚合抄出字段：{@code parentId}、{@code icon} 是聚合里的 {@code Optional}，空就是 null。 */
  public static CategoryResponse of(Category category) {
    return new CategoryResponse(
        category.getId(),
        category.getType(),
        category.getParentId().orElse(null),
        category.getName(),
        category.getIcon().orElse(null),
        category.isPassiveIncome(),
        category.isPrincipalFlow(),
        category.getSortOrder(),
        category.getStatus(),
        category.isPreset());
  }
}
