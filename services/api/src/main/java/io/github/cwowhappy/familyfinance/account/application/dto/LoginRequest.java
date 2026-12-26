package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录的请求（设计 2.1 节）。
 *
 * <p>只有两个必填的字段：格式或长度不合法的用户名当作不存在处理（ACC-I63，统一报“用户名或密码错误”， 不报校验错），超长的用户名由 {@code Username} 在服务端拒绝。
 *
 * @param username 用户名
 * @param password 口令的明文，请求上只留一个宽松的长度上限
 */
public record LoginRequest(
    @NotBlank(message = "用户名不能为空") String username,
    @NotBlank(message = "密码不能为空") @Size(max = 200, message = "密码太长") String password) {}
