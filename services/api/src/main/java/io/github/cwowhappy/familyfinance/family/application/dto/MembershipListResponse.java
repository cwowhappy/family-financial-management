package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 家庭的成员列表（设计 2.1 节）：只含状态正常的成员，管理员在前，其余按加入时间、标识（顺序在应用服务里排）。
 *
 * @param items 成员，按上面的次序排好
 */
public record MembershipListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MembershipResponse> items) {}
