package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.FamilyStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 家庭（设计 2.1 节）：创建、修改和查当前家庭三个接口的响应。接口层不碰领域对象（代码规范 3.6）， 字段从聚合和成员关系抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：它们实际一定出现（创建家庭时家庭账本和创建人的档案一起建好）， 契约里不标的话前端生成的类型全是可选的。
 *
 * @param id 家庭的标识
 * @param name 名称（去掉首尾空白后存的）
 * @param avatar 头像（预置图标集里的键）
 * @param status 状态（正常、已解散）
 * @param myRole 当前用户在这个家庭里的角色
 * @param myMembershipId 当前用户的成员关系的标识
 * @param ledgerId 家庭账本的标识
 * @param memberCount 状态正常的成员数
 * @param profileCount 档案数（含已归档的）
 * @param createdAt 创建的时刻
 * @param updatedAt 最后修改的时刻
 */
public record FamilyResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String avatar,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FamilyStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FamilyRole myRole,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID myMembershipId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID ledgerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int memberCount,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long profileCount,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {}
