package io.github.cwowhappy.familyfinance.family.domain;

/** 成员怎么结束的（设计 3.2 节的 {@code family_memberships.left_reason}），只在已结束的记录上有值。 */
public enum LeaveReason {

  /** 主动退出（BR-04：管理员不能退出）。 */
  VOLUNTARY,

  /** 被管理员移除。 */
  REMOVED,

  /** 家庭解散时全部状态正常的成员关系一起结束。 */
  DISSOLVED
}
