package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/**
 * 手机号已被其它账号绑定（FS-ACC-01 异常第 9 条、需求第 9 条；F-006 设计 2.5 节）。
 *
 * <p>异常消息里没有号码（明文不进响应和日志，安全设计第 7 章）。
 */
public class PhoneTakenException extends DomainException {

  /** 用统一的提示语构造。 */
  public PhoneTakenException() {
    super(AccountErrorCode.ACC_PHONE_TAKEN, "这个手机号已被其它账号使用");
  }
}
