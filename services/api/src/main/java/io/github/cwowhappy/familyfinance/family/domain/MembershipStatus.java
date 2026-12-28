package io.github.cwowhappy.familyfinance.family.domain;

/** 成员关系的状态（设计 3.2 节的 {@code family_memberships.status}）。已结束的记录不再变，再次加入是新增一条记录（决策 05）。 */
public enum MembershipStatus {

  /** 正常：用户当前在这个家庭里。 */
  ACTIVE,

  /** 已退出：用户自己退出的（离开原因是 VOLUNTARY）。 */
  LEFT,

  /** 已移除：被管理员移除，或者家庭解散（离开原因是 REMOVED、DISSOLVED）。 */
  REMOVED
}
