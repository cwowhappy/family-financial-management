package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.InvitationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 邀请（设计 2.1 节）：生成、查看有效两个接口的响应。 接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：它们实际一定出现，契约里不标的话前端生成的类型是可选的。
 *
 * @param id 邀请的标识
 * @param code 邀请码（8 位）
 * @param status 状态（有效、已使用、已失效）
 * @param createdAt 创建的时刻
 * @param expiresAt 有效期至（创建时刻加 7 天）
 */
public record InvitationResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) InvitationStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt) {}
