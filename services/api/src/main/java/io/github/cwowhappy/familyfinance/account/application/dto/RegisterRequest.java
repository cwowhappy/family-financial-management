package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册的请求（设计 2.1 节）。
 *
 * <p>用户名的字符和长度由 Bean Validation 分别拦（ACC-I04：长度不对是 {@code SIZE}，字符不对是 {@code INVALID_FORMAT}）， 所以
 * {@code @Pattern} 只管字符，不管长度；口令的长度按码点数算， 交给 {@code PasswordPolicyDomainService} 验，这里只留
 * {@code @NotBlank} 和一个宽松的上限（设计 2.3 节：{@code @Size} 数的是 UTF-16 的单元，一个表情会被数成两个）。
 *
 * @param inviteCode 注册邀请码
 * @param username 用户名，字母、数字、下划线，以字母开头，3 到 32 个字符
 * @param password 口令的明文，8 到 64 个字符按码点数由口令规则验
 * @param nickname 昵称，可空，缺省时取“用户”加标识的后四位
 */
public record RegisterRequest(
    @NotBlank(message = "注册邀请码不能为空") String inviteCode,
    @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 32, message = "用户名必须是 3 到 32 个字符")
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]*$", message = "用户名只能是字母、数字、下划线，以字母开头")
        String username,
    @NotBlank(message = "密码不能为空") @Size(max = 200, message = "密码太长") String password,
    @Size(max = 20, message = "昵称最多 20 个字符") String nickname) {}
