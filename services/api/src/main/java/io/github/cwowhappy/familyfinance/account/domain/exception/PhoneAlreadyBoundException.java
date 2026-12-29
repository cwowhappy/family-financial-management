package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 已经绑定手机号的账号再绑另一个号码（需求第 8 条；F-006 设计 2.5 节）。 */
public class PhoneAlreadyBoundException extends DomainException {

  /** 用统一的提示语构造。 */
  public PhoneAlreadyBoundException() {
    super(AccountErrorCode.ACC_PHONE_ALREADY_BOUND, "这个账号已经绑定了手机号，请先解绑");
  }
}
