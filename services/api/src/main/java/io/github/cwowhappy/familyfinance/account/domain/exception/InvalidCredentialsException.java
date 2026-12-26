package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 用户名或口令错误，统一提示，不说明是哪一项（FS-ACC-01 异常第 4 条）。 */
public class InvalidCredentialsException extends DomainException {

  /** 用统一的提示语构造。 */
  public InvalidCredentialsException() {
    super(AccountErrorCode.ACC_INVALID_CREDENTIALS, "用户名或密码错误");
  }
}
