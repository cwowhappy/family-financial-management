package io.github.cwowhappy.familyfinance.account.domain.exception;

/**
 * 短信没有发出去（设计 1.4 节）：外部服务不可用、超时，或阿里云返回业务错误码。
 *
 * <p>不是业务规则违规，不挂错误码；应用服务捕获后抛挂 {@code ACC_SMS_SEND_FAILED} 的领域异常（设计 2.5 节），让用户立刻可重试。
 */
public class SmsDeliveryException extends RuntimeException {

  /** 用统一的提示语构造（异常消息里没有号码和验证码）。 */
  public SmsDeliveryException() {
    super("验证码短信没有发出去");
  }

  /** 带底层的原因构造（超时、SDK 的异常）；消息同样不带号码和验证码。 */
  public SmsDeliveryException(Throwable cause) {
    super("验证码短信没有发出去", cause);
  }
}
