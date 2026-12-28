package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 成员绑定的档案（设计 2.1 节的 {@code profile}）：成员列表的每一项里嵌着的一小块， 只有成员列表用得到。
 *
 * @param id 档案的标识
 * @param name 姓名
 */
public record MembershipProfileResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name) {}
