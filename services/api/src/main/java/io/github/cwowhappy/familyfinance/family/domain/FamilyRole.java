package io.github.cwowhappy.familyfinance.family.domain;

/** 家庭成员的角色（设计 3.2 节的 {@code family_memberships.role}）。 */
public enum FamilyRole {

  /** 管理员：家庭信息、成员、邀请、转让和解散都由它做（有且只有一位，FS-ACC-05）。 */
  ADMIN,

  /** 成员：能看家庭、记家庭账本，不能做管理的操作。 */
  MEMBER,

  /** 只读：能看家庭和家庭账本，不能记账。 */
  READ_ONLY
}
