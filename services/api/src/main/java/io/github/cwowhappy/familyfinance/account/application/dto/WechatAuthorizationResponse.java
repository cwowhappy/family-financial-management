package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 发起微信授权的响应（F-006 设计 2.2 节）：跳转到微信（或替身回到本站回调）要打开的地址。
 *
 * @param authorizationUrl 发起授权要跳转的地址
 */
public record WechatAuthorizationResponse(
    @Schema(description = "发起授权要跳转的地址", requiredMode = Schema.RequiredMode.REQUIRED)
        String authorizationUrl) {}
