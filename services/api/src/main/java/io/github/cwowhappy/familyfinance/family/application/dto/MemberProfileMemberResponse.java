package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 成员档案绑定着的成员（设计 2.3 节的 {@code member}）：档案的响应里嵌着它， 没有绑定的档案上这一项是 {@code null}。
 *
 * @param userId 成员的用户标识
 * @param nickname 昵称
 * @param username 用户名（小写）
 */
public record MemberProfileMemberResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID userId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String nickname,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username) {}
