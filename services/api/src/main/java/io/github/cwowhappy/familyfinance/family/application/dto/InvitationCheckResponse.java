package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 校验邀请的响应（设计 2.2 节）：家庭名称、有效期至、还没有绑定的状态正常的档案。 校验不通过时不返回家庭名称——响应是统一的错误（错误码照设计 2.2 节）。
 *
 * <p>每个字段都标了必填：它们实际一定出现（{@code unboundProfiles} 没有可绑定的档案时是空列表，不是 null）， 契约里不标的话前端生成的类型是可选的。
 *
 * @param familyName 家庭的名称
 * @param expiresAt 邀请的有效期至
 * @param unboundProfiles 还没有绑定的状态正常的档案（家庭里没有时是空列表）
 */
public record InvitationCheckResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String familyName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        List<InvitationProfileResponse> unboundProfiles) {}
