package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 同一验证码输错 5 次已作废，要重新获取（需求第 6 条；F-006 设计 2.5 节）。 */
public class VerificationCodeRevokedException extends DomainException {

  /** 用统一的提示语构造。 */
  public VerificationCodeRevokedException() {
    super(AccountErrorCode.ACC_VERIFICATION_CODE_REVOKED, "验证码已作废，请重新获取");
  }
}
