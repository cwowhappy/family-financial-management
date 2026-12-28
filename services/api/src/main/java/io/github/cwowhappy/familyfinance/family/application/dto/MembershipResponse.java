package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.JoinMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 家庭的成员（设计 2.1 节）：成员列表接口的响应项。接口层不碰领域对象（代码规范 3.6）， 字段从成员关系、用户和档案抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：键实际一定出现；{@code profile} 的值可空（成员可能没有绑定档案）， 照 {@code AccountResponse} 的写法标 {@code
 * nullable = true}（文档里由 {@code OpenApiConfig} 的定制器写成 {@code anyOf}）。
 *
 * @param id 成员关系的标识
 * @param userId 成员的用户标识
 * @param username 用户名（小写）
 * @param nickname 昵称
 * @param profile 绑定的档案，没有绑定时为 null
 * @param role 角色（管理员、成员、只读）
 * @param joinMethod 加入方式（创建家庭、接受邀请）
 * @param joinedAt 加入的时刻
 */
public record MembershipResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID userId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String nickname,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
        MembershipProfileResponse profile,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FamilyRole role,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) JoinMethod joinMethod,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant joinedAt) {}
