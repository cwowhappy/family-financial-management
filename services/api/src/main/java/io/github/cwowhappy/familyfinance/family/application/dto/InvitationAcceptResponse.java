package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 接受邀请的响应（设计 2.2 节）：加入了哪个家庭、家庭账本是哪一本（当前账本已经切过去）。 每个字段都标了必填：它们实际一定出现。
 *
 * @param familyId 加入的家庭的标识
 * @param ledgerId 家庭账本的标识（接受成功之后当前账本已经切到它）
 */
public record InvitationAcceptResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID familyId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID ledgerId) {}
