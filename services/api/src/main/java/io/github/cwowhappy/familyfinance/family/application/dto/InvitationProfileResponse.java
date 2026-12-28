package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 校验邀请的响应里的一项未绑定的档案（设计 2.2 节的 {@code unboundProfiles}：{@code { id, name, relationship }}）。 顶层
 * record 照 {@code MembershipProfileResponse} 的做法——schema 名干净，并且落在“{@code *Response} 的属性全在 required
 * 里”的契约检查里。
 *
 * @param id 档案的标识
 * @param name 姓名
 * @param relationship 和本人的关系
 */
public record InvitationProfileResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Relationship relationship) {}
