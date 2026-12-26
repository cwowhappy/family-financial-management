package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改密码的请求（设计 2.2 节）。
 *
 * <p>请求上只留必填和一个宽松的上限：当前口令对不对由 {@code PasswordService} 对着散列值验， 新口令的长度按码点数算，交给 {@code
 * PasswordPolicyDomainService} 验（设计 2.3 节：{@code @Size} 数的是 UTF-16 的单元，一个表情会被数成两个）。
 *
 * @param currentPassword 当前的口令
 * @param newPassword 新的口令，8 到 64 个字符按码点数由口令规则验
 */
public record ChangePasswordRequest(
    @NotBlank(message = "当前密码不能为空") String currentPassword,
    @NotBlank(message = "密码不能为空") @Size(max = 200, message = "密码太长") String newPassword) {}
