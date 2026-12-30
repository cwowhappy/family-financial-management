package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 60 秒内重复发送验证码（FS-ACC-01 异常第 7 条；F-006 设计 2.5 节）。 */
public class SmsTooFrequentException extends DomainException {

  /** 用统一的提示语构造。 */
  public SmsTooFrequentException() {
    super(AccountErrorCode.ACC_SMS_TOO_FREQUENT, "发送验证码太频繁，请稍后再试");
  }
}
