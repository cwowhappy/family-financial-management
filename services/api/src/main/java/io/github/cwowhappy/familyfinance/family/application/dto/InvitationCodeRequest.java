package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 校验邀请的请求（设计 2.2 节的 {@code POST /invitations/check}）：只用请求体传邀请码， 不放在路径或查询参数里——请求日志记路径，邀请码不该进日志。
 *
 * <p>码的规范化（去首尾空白、转大写、去掉中间的连字符和空格）和格式核对在应用服务里做 （{@code InvitationCodeGenerator}，设计 2.2
 * 节末段），边缘只拦“没有给”。
 *
 * @param code 邀请码，8 位，输入时不区分大小写
 */
public record InvitationCodeRequest(@NotBlank(message = "邀请码不能为空") String code) {}
