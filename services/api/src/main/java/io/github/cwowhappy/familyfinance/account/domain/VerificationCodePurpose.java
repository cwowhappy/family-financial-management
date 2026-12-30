package io.github.cwowhappy.familyfinance.account.domain;

/** 验证码的用途（设计 1.2.3 节）：取值和迁移 V0022 的 {@code ck_verification_codes_purpose} 一致。 */
public enum VerificationCodePurpose {
  /** 绑定手机号（需求第 4 条）。 */
  BIND_PHONE,

  /** 用短信验证码找回密码（需求第 30 条）。 */
  RESET_PASSWORD
}
