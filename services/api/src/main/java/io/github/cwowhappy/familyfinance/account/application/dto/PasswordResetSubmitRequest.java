package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 提交重置密码的请求（F-006 设计 2.1 节）。
 *
 * <p>请求上只留必填、验证码的格式和一个宽松的上限（照 {@code ChangePasswordRequest} 的写法）：用户名格式不合法要在应用服务里按“用户不存在”走
 * （RST-I02，不加 {@code @Pattern}）；code 的 6 位 {@code @Pattern} 照 {@code BindPhoneRequest.code} 的口径；
 * 新口令的长度按码点数算、弱口令与同名的规则交给 {@code PasswordPolicyDomainService} 验——它在查用户之前（决策 02，RST-I07）。
 *
 * <p>用户名和验证码的前后空白在 compact 构造器里去掉、纯空白归一成 {@code null}（设计 1.2.1 节）； newPassword 不
 * trim——口令里的空白是有意义的（照 {@code ChangePasswordRequest} 的写法）。
 *
 * @param username 要找回的用户名
 * @param code 收到的 6 位数字验证码
 * @param newPassword 新的口令，8 到 64 个字符按码点数由口令规则验
 */
public record PasswordResetSubmitRequest(
    @NotBlank(message = "用户名不能为空") String username,
    @NotBlank(message = "验证码不能为空") @Pattern(regexp = "\\d{6}", message = "请输入 6 位数字的验证码")
        String code,
    @NotBlank(message = "密码不能为空") @Size(max = 200, message = "密码太长") String newPassword) {

  public PasswordResetSubmitRequest {
    username = username == null || username.isBlank() ? null : username.trim();
    code = code == null || code.isBlank() ? null : code.trim();
    // newPassword 不 trim：口令里的空白是有意义的
  }
}
