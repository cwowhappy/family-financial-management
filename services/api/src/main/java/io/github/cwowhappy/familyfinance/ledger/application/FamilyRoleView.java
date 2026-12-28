package io.github.cwowhappy.familyfinance.ledger.application;

/**
 * 家庭成员的角色（设计 1.4 节的端口）：{@code family.domain.FamilyRole} 的跨模块视图—— {@code ledger} 引用不了 {@code family}
 * 的领域层（代码规范 3.4，由架构规则强制）， 角色经这个枚举传递，取值和 {@code FamilyRole} 一一对应。
 */
public enum FamilyRoleView {

  /** 管理员。 */
  ADMIN,

  /** 成员。 */
  MEMBER,

  /** 只读。 */
  READ_ONLY
}
