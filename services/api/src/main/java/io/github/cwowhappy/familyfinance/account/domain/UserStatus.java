package io.github.cwowhappy.familyfinance.account.domain;

/**
 * 用户的状态（设计 3.2 节的 {@code users.status}）。
 *
 * <p>注销账号随 F-006 的账号安全一起做，这次只有注册产生的正常状态。
 */
public enum UserStatus {
  /** 正常。 */
  ACTIVE,

  /** 已注销。 */
  DELETED
}
