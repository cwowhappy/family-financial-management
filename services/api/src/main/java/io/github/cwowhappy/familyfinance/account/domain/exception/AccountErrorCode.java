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
  ACC_PASSWORD_CHANGE_REQUIRED("ACC_PASSWORD_CHANGE_REQUIRED"),

  /** 验证码不正确或已过期（FS-ACC-01 异常第 6 条；F-006 设计 2.5 节）。 */
  ACC_VERIFICATION_CODE_INVALID("ACC_VERIFICATION_CODE_INVALID"),

  /** 同一验证码输错 5 次已作废，要重新获取（需求第 6 条；F-006 设计 2.5 节）。 */
  ACC_VERIFICATION_CODE_REVOKED("ACC_VERIFICATION_CODE_REVOKED"),

  /** 已绑定手机号的账号再绑（需求第 8 条；F-006 设计 2.5 节）。 */
  ACC_PHONE_ALREADY_BOUND("ACC_PHONE_ALREADY_BOUND"),

  /** 已绑定微信的账号再绑（需求第 23 条；F-006 设计 2.5 节）。 */
  ACC_WECHAT_ALREADY_BOUND("ACC_WECHAT_ALREADY_BOUND"),

  /** 没绑定手机号就解绑（需求第 13 条的反向；F-006 设计 2.5 节）。 */
  ACC_PHONE_NOT_BOUND("ACC_PHONE_NOT_BOUND"),

  /** 没绑定微信就解绑（F-006 设计 2.5 节）。 */
  ACC_WECHAT_NOT_BOUND("ACC_WECHAT_NOT_BOUND"),

  /** 手机号已被其它账号绑定（FS-ACC-01 异常第 9 条、需求第 9 条；F-006 设计 2.5 节）。 */
  ACC_PHONE_TAKEN("ACC_PHONE_TAKEN"),

  /** 微信已被其它账号绑定（需求第 20 条；F-006 设计 2.5 节）。 */
  ACC_WECHAT_TAKEN("ACC_WECHAT_TAKEN"),

  /** 60 秒内重复发送验证码（FS-ACC-01 异常第 7 条；F-006 设计 2.5 节）。 */
  ACC_SMS_TOO_FREQUENT("ACC_SMS_TOO_FREQUENT"),

  /** 当天发送的验证码条数用完（需求第 7 条；F-006 设计 2.5 节）。 */
  ACC_SMS_DAILY_LIMIT_REACHED("ACC_SMS_DAILY_LIMIT_REACHED"),

  /** 短信没有发出去（需求第 10 条；F-006 设计 2.5 节）。 */
  ACC_SMS_SEND_FAILED("ACC_SMS_SEND_FAILED");

  private final String code;

  AccountErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
