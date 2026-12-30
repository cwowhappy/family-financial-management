package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 发找回验证码的请求（F-006 设计 2.1 节）：只有 {@code @NotBlank}——用户名格式不合法不能在这里拦成参数校验， 要在应用服务里归到 {@code phoneMasked
 * = null}（RST-I02：用户名不存在、格式不合法、没绑定三种情形同一响应， 需求第 27 条），所以不加 {@code @Pattern}（照 {@code
 * RegisterRequest.username} 的先例）。
 *
 * <p>前后空白的归一化在 compact 构造器里做（设计 1.2.1 节）：构造时去掉前后空白、纯空白归一成 {@code null}—— Bean Validation
 * 在构造之后执行，三种缺失的输入都只违反 {@code @NotBlank}、只有一条明细。
 *
 * @param username 要找回的用户名
 */
public record PasswordResetCodeRequest(@NotBlank(message = "用户名不能为空") String username) {

  public PasswordResetCodeRequest {
    username = username == null || username.isBlank() ? null : username.trim();
  }
}
