package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 标签（设计 2.2 节）：标签列表接口的响应项和写接口的响应。接口层不碰领域对象（代码规范 3.6）， 字段从聚合抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：键实际一定出现（照 CategoryResponse 的写法）。
 *
 * @param id 标签的标识
 * @param name 名称（去掉首尾空白后存的）
 * @param createdAt 创建时间
 * @param updatedAt 修改时间（改名时更新）
 */
public record TagResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {

  /** 从聚合抄出字段。 */
  public static TagResponse of(Tag tag) {
    return new TagResponse(tag.getId(), tag.getName(), tag.getCreatedAt(), tag.getUpdatedAt());
  }
}
