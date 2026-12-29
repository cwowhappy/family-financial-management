package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 发绑定验证码的请求（F-006 设计 2.2 节）。
 *
 * <p>格式由 {@code @NotBlank} 加 {@code @Pattern} 拦（需求第 5 条）：缺省或空白是 {@code NOT_BLANK}， 格式不对是 {@code
 * INVALID_FORMAT}、消息“请输入正确的手机号”。前后空白的归一化在 compact 构造器里做 （仓库没有“校验之前先 trim”的机制，设计 1.2.1
 * 节）：构造时去掉前后空白、纯空白归一成 {@code null}——Bean Validation 在构造之后执行， 三种缺失的输入都只违反 {@code @NotBlank}、只有一条明细。
 *
 * @param phone 要绑定的大陆手机号，11 位、1 开头、第二位 3 到 9
 */
public record SendPhoneCodeRequest(
    @NotBlank(message = "手机号不能为空") @Pattern(regexp = "1[3-9]\\d{9}", message = "请输入正确的手机号")
        String phone) {

  public SendPhoneCodeRequest {
    phone = phone == null || phone.isBlank() ? null : phone.trim();
  }
}
