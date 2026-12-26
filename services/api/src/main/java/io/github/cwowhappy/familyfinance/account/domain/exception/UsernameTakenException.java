package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 用户名已经被占用（FS-ACC-01 异常第 2 条）。 */
public class UsernameTakenException extends DomainException {

  /** 用统一的提示语构造。 */
  public UsernameTakenException() {
    super(AccountErrorCode.ACC_USERNAME_TAKEN, "这个用户名已经被占用了");
  }
}
