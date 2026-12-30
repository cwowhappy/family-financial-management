package io.github.cwowhappy.familyfinance.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 绑定手机号的请求（F-006 设计 2.2 节）：验证码行按手机号的盲索引存，校验时必须知道“验证的是哪个号码的码”， 所以正文里带号码本身
 * （用户输错号码能当场发现，服务端也无状态可查“当前正在绑哪个号码”）。
 *
 * <p>两个字段的约束同发码的请求：手机号是 {@code @NotBlank} 加 11 位的 {@code @Pattern}，验证码是 {@code @NotBlank} 加 6 位数字的
 * {@code @Pattern}（与找回接口的 code 同口径）。前后空白在 compact 构造器里去掉、纯空白归一成 {@code null} （设计 1.2.1 节）。
 *
 * @param phone 要绑定的大陆手机号，11 位、1 开头、第二位 3 到 9
 * @param code 收到的 6 位数字验证码
 */
public record BindPhoneRequest(
    @NotBlank(message = "手机号不能为空") @Pattern(regexp = "1[3-9]\\d{9}", message = "请输入正确的手机号")
        String phone,
    @NotBlank(message = "验证码不能为空") @Pattern(regexp = "\\d{6}", message = "请输入 6 位数字的验证码")
        String code) {

  public BindPhoneRequest {
    phone = phone == null || phone.isBlank() ? null : phone.trim();
    code = code == null || code.isBlank() ? null : code.trim();
  }
}
