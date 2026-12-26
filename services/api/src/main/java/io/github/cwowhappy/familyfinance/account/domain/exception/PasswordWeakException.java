package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 口令是常见弱口令（FS-ACC-01 异常第 3 条）。 */
public class PasswordWeakException extends DomainException {

  /** 用统一的提示语构造。 */
  public PasswordWeakException() {
    super(AccountErrorCode.ACC_PASSWORD_WEAK, "这个密码太常见，请换一个");
  }
}
