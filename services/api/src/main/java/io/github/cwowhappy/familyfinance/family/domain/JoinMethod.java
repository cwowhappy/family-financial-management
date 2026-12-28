package io.github.cwowhappy.familyfinance.family.domain;

/** 成员怎么进的家庭（设计 3.2 节的 {@code family_memberships.join_method}）。 */
public enum JoinMethod {

  /** 创建家庭：创建人的成员关系。 */
  CREATED,

  /** 接受邀请：被邀请人凭邀请码加入。 */
  INVITED
}
