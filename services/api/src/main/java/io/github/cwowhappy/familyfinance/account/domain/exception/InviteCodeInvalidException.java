package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;

/** 注册邀请码不正确（FS-ACC-01 异常第 1 条）。 */
public class InviteCodeInvalidException extends DomainException {

  /** 用统一的提示语构造。 */
  public InviteCodeInvalidException() {
    super(AccountErrorCode.ACC_INVITE_CODE_INVALID, "注册邀请码不正确");
  }
}
