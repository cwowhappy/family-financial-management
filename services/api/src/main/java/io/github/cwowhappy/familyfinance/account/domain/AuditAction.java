package io.github.cwowhappy.familyfinance.account.domain;

/** 审计日志的动作（安全设计第 10 章）。M1 里会用到的是登录、退出和密码的这几样，加上家庭的五个动作（F-004 决策 11）和账本设置的一个动作（F-005 决策 14）。 */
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
  PASSWORD_RESET_BY_OPERATOR,

  /** 生成家庭邀请。 */
  FAMILY_INVITATION_CREATED,

  /** 家庭成员加入。 */
  FAMILY_MEMBER_JOINED,

  /** 移除家庭成员。 */
  FAMILY_MEMBER_REMOVED,

  /** 转让家庭管理员。 */
  FAMILY_ADMIN_TRANSFERRED,

  /** 解散家庭。 */
  FAMILY_DISSOLVED,

  /** 账本的启用的币种被修改（账本设置，F-005 决策 14；正文在 {@code detail} 里带改前改后）。 */
  LEDGER_SETTINGS_CHANGED
}
