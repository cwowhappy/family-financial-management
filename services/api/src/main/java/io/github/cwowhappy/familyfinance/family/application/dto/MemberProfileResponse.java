package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 成员档案（设计 2.3 节）：成员档案的列表、新增、修改、归档、取消归档五个接口的响应。 接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：键实际一定出现；{@code birthDate}、{@code member} 的值可空， 照 {@code AccountResponse} 的写法标 {@code
 * nullable = true}（文档里由 {@code OpenApiConfig} 的定制器写成 {@code anyOf}）。
 *
 * @param id 档案的标识
 * @param name 姓名（去掉首尾空白后存的）
 * @param relationship 和本人的关系
 * @param birthDate 出生日期，可空
 * @param status 状态（正常、已归档）
 * @param member 绑定着的成员（{@code userId}、昵称、用户名），没有绑定时为 null
 * @param createdAt 创建的时刻
 * @param updatedAt 最后修改的时刻
 */
public record MemberProfileResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Relationship relationship,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) LocalDate birthDate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ProfileStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
        MemberProfileMemberResponse member,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {}
