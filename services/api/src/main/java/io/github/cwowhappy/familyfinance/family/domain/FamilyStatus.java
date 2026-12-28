package io.github.cwowhappy.familyfinance.family.domain;

/** 家庭的状态（设计 3.2 节的 {@code families.status}）。 */
public enum FamilyStatus {

  /** 正常：成员、邀请、档案都在家庭上运作。 */
  ACTIVE,

  /** 已解散：数据和审计日志保留，成员关系都已结束，账本已删除。 */
  DISSOLVED
}
