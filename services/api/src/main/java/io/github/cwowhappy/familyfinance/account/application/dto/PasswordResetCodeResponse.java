package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 发找回验证码的响应（F-006 设计 2.1 节）：验证码将发往的手机号的掩码。
 *
 * <p>{@code phoneMasked} 是 null 的分支是正常响应（200，不是错误）：用户名不存在、格式不合法或没绑定手机号三种情形同一个形状 （需求第 27 条，决策
 * 02）——不让未登录的人试出哪些用户名存在。键一定出现、值可以是 null，所以照 {@code UserResponse} 的口径标 {@code REQUIRED} 加 {@code
 * nullable}（契约里不标的话前端生成的类型全是可选的）。
 *
 * @param phoneMasked 掩码号码（前 3 后 4，如 {@code 138****5678}）；三种缺失情形是 null
 */
public record PasswordResetCodeResponse(
    @Schema(
            description = "验证码将发往的手机号的掩码（前 3 后 4）；用户名不存在、格式不合法或没绑定时是 null",
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true)
        String phoneMasked) {}
