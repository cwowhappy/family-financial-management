package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 会话列表里的一项（设计 2.2 节）：接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来， 令牌的散列值不出去（安全设计 3.1）。
 *
 * <p>每个字段都标了必填：键实际一定出现，契约里不标的话前端生成的类型全是可选的。 ipAddress 和 userAgent 另标可空（建表语句没有 NOT NULL， 直接赋值也可能为
 * null）：键一定出现、值可能是 null。
 *
 * @param id 会话的标识
 * @param createdAt 登录的时刻
 * @param lastUsedAt 最近使用的时间（最多偏差 1 分钟：顺延满 1 分钟才写库，设计 1.2 节）
 * @param expiresAt 过期的时间
 * @param ipAddress 登录的地址，可空
 * @param userAgent 登录的客户端，可空
 * @param isCurrent 是不是发这次请求的会话
 */
public record SessionResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant lastUsedAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String ipAddress,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String userAgent,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isCurrent) {}
