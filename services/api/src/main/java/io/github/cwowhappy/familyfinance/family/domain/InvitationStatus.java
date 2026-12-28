package io.github.cwowhappy.familyfinance.family.domain;

/** 邀请的状态（设计 3.2 节的 {@code invitations.status}）。过期不改状态：ACTIVE 且有效期至早于现在的按无效处理。 */
public enum InvitationStatus {

  /** 有效：可以凭它接受邀请；同一家庭同时只有一条（ACC-R02）。 */
  ACTIVE,

  /** 已使用：有人凭它加入了。 */
  USED,

  /** 已失效：重新生成、生成它的管理员不再是管理员、移除成员、家庭解散时旧的邀请变成这个状态。 */
  INVALID
}
