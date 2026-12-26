package io.github.cwowhappy.familyfinance.account.domain;

/** 审计日志的动作（安全设计第 10 章）。M1 里会用到的是登录、退出和密码的这几样。 */
public enum AuditAction {
  /** 登录成功。 */
  LOGIN_SUCCESS,

  /** 登录失败。 */
  LOGIN_FAILURE,

  /** 退出登录。 */
  LOGOUT,

  /** 用户自己修改密码。 */
  PASSWORD_CHANGE,

  /** 运维命令重置密码。 */
  PASSWORD_RESET_BY_OPERATOR
}
