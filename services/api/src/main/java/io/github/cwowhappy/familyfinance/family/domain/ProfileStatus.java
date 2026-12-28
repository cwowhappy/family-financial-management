package io.github.cwowhappy.familyfinance.family.domain;

/** 成员档案的状态（设计 3.2 节的 {@code member_profiles.status}）。归档是状态，数据保留；删除是物理删除，两回事（数据模型 3.7 节）。 */
public enum ProfileStatus {

  /** 正常：能被家庭账本的流水引用、能被绑定。 */
  ACTIVE,

  /** 已归档：不再出现在选择的列表里，历史流水不受影响；编辑引用它的流水时按原来的档案放行（需求 36）。 */
  ARCHIVED
}
