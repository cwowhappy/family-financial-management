package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 当天发送的验证码条数用完（需求第 7 条；F-006 设计 2.5 节）。 */
public class SmsDailyLimitReachedException extends DomainException {

  /** 用统一的提示语构造。 */
  public SmsDailyLimitReachedException() {
    super(AccountErrorCode.ACC_SMS_DAILY_LIMIT_REACHED, "今天发送的验证码已达上限，请明天再试");
  }
}
