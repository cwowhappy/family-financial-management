package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 用户（设计 2.1 节的注册、登录响应）：接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来。
 *
 * <p>每个字段都标了必填：它们实际一定出现（nickname 在聚合里缺省时补默认值，列也是 NOT NULL）， 契约里不标的话前端生成的类型全是可选的。
 *
 * @param id 用户的标识
 * @param username 用户名（小写）
 * @param nickname 昵称
 * @param mustChangePassword 是否必须先改密码
 * @param createdAt 注册的时刻
 */
public record UserResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String nickname,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean mustChangePassword,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt) {}
