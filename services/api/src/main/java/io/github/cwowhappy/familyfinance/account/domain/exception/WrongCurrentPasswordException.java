package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 当前口令不对（FS-ACC-01 账号安全第 6 步）。 */
public class WrongCurrentPasswordException extends DomainException {

  /** 用统一的提示语构造。 */
  public WrongCurrentPasswordException() {
    super(AccountErrorCode.ACC_WRONG_CURRENT_PASSWORD, "当前密码不对");
  }
}
