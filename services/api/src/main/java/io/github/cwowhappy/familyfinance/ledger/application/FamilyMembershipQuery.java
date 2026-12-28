package io.github.cwowhappy.familyfinance.ledger.application;

import java.util.Optional;
import java.util.UUID;

/**
 * 查家庭成员的角色（F-001 的决策 12 留的口子；设计 1.4 节）：家庭账本的角色解析要问 “这个人有没有状态正常的成员关系、是什么角色”，这件事属于家庭模块—— 端口定义在 {@code
 * ledger}，由 {@code family.application.FamilyMembershipQueryImpl} 实现，两个模块不互相依赖。
 */
public interface FamilyMembershipQuery {

  /** 用户状态正常的成员关系（BR-01：一个用户同时最多一个）；不是任何家庭的成员时为空。 */
  Optional<ActiveFamilyMembership> activeMembershipOf(UUID userId);
}
