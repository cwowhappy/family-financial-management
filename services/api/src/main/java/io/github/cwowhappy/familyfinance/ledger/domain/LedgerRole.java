package io.github.cwowhappy.familyfinance.ledger.domain;

/**
 * 账本里的角色（GR-05）。家庭账本按成员关系解析出管理员、成员、只读三种（决策 02： {@code OWNER} 不用于家庭账本）；个人账本和示例账本只有所有者一种（设计 1.3 节）。
 */
public enum LedgerRole {

  /** 所有者：个人账本、示例账本的本人（决策 02：家庭账本上不解析出 OWNER）。 */
  OWNER,

  /** 管理员：家庭账本的管理员。 */
  ADMIN,

  /** 成员：家庭账本的普通成员。 */
  MEMBER,

  /** 只读成员：只能查看家庭账本和报表（P2）。 */
  READ_ONLY
}
