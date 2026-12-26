package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 口令和用户名相同（FS-ACC-01 异常第 3 条）。 */
public class PasswordEqualsUsernameException extends DomainException {

  /** 用统一的提示语构造。 */
  public PasswordEqualsUsernameException() {
    super(AccountErrorCode.ACC_PASSWORD_EQUALS_USERNAME, "密码不能和用户名相同");
  }
}
