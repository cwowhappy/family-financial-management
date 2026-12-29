package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 没绑定手机号就解绑（需求第 13 条的反向；F-006 设计 2.5 节）。 */
public class PhoneNotBoundException extends DomainException {

  /** 用统一的提示语构造。 */
  public PhoneNotBoundException() {
    super(AccountErrorCode.ACC_PHONE_NOT_BOUND, "这个账号还没有绑定手机号");
  }
}
