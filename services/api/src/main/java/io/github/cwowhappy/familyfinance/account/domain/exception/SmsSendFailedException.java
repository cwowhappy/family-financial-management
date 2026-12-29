package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 短信没有发出去（需求第 10 条；F-006 设计 1.4、2.5 节）：应用服务捕获 {@code SmsDeliveryException} 之后抛的
 * 业务异常，刚插的验证码行已删掉，用户立刻可重试。
 */
public class SmsSendFailedException extends DomainException {

  /** 用统一的提示语构造。 */
  public SmsSendFailedException() {
    super(AccountErrorCode.ACC_SMS_SEND_FAILED, "验证码发送失败，请稍后重试");
  }
}
