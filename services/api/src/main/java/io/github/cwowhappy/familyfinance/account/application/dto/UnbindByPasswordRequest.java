package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 解绑的请求（F-006 决策 15）：解绑手机号和解绑微信共用（两个动作都要输当前密码，需求第 13、23 条）。
 *
 * <p>口令对不对由应用服务对着散列值验，这里只留必填和一个宽松的上限（照 {@code ChangePasswordRequest} 的写法： {@code @Size} 数的是 UTF-16
 * 的单元，宽松上限只挡超长的输入）。
 *
 * @param currentPassword 当前的口令
 */
public record UnbindByPasswordRequest(
    @NotBlank(message = "当前密码不能为空") @Size(max = 200, message = "密码太长") String currentPassword) {}
