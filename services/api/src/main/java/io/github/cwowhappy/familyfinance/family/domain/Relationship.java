package io.github.cwowhappy.familyfinance.family.domain;

/** 档案和本人的关系（设计 3.2 节的 {@code member_profiles.relationship}），以家庭的创建人为准。 */
public enum Relationship {

  /** 本人。 */
  SELF,

  /** 配偶。 */
  SPOUSE,

  /** 子女。 */
  CHILD,

  /** 父母。 */
  PARENT,

  /** 兄弟姐妹。 */
  SIBLING,

  /** 其他。 */
  OTHER
}
