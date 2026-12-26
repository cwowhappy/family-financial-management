package io.github.cwowhappy.familyfinance.account.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * account 模块业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.3 节，每条对应规格里的一处“异常与边界”。
 */
public enum AccountErrorCode implements ErrorCode {
  /** 注册邀请码不正确（FS-ACC-01 异常第 1 条）。 */
  ACC_INVITE_CODE_INVALID("ACC_INVITE_CODE_INVALID"),

  /** 用户名已被占用（FS-ACC-01 异常第 2 条）。 */
  ACC_USERNAME_TAKEN("ACC_USERNAME_TAKEN"),

  /** 口令是常见弱口令（FS-ACC-01 异常第 3 条）。 */
  ACC_PASSWORD_WEAK("ACC_PASSWORD_WEAK"),

  /** 口令和用户名相同（FS-ACC-01 异常第 3 条）。 */
  ACC_PASSWORD_EQUALS_USERNAME("ACC_PASSWORD_EQUALS_USERNAME"),

  /** 用户名或口令错误（FS-ACC-01 异常第 4 条）。 */
  ACC_INVALID_CREDENTIALS("ACC_INVALID_CREDENTIALS"),

  /** 账号被锁定（FS-ACC-01 异常第 5 条）。 */
  ACC_ACCOUNT_LOCKED("ACC_ACCOUNT_LOCKED"),

  /** 当前口令不对（FS-ACC-01 账号安全第 6 步）。 */
  ACC_WRONG_CURRENT_PASSWORD("ACC_WRONG_CURRENT_PASSWORD"),

  /** 必须先改密码（FS-ACC-01 找回密码第 11 步）。403，由过滤器写响应，见设计 2.4 节。 */
  ACC_PASSWORD_CHANGE_REQUIRED("ACC_PASSWORD_CHANGE_REQUIRED");

  private final String code;

  AccountErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
