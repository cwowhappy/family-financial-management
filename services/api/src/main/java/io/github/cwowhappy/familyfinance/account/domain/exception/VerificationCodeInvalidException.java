package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 验证码不正确或已过期（FS-ACC-01 异常第 6 条；F-006 设计 2.5 节）。 */
public class VerificationCodeInvalidException extends DomainException {

  /** 用统一的提示语构造。 */
  public VerificationCodeInvalidException() {
    super(AccountErrorCode.ACC_VERIFICATION_CODE_INVALID, "验证码不正确或已过期，请重新获取");
  }
}
