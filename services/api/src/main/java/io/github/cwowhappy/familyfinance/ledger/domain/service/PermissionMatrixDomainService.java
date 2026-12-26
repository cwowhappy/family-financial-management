package io.github.cwowhappy.familyfinance.ledger.domain.service;

import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRole;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;

/**
 * 账本访问权限的判定（GR-05；安全设计 4.1，决策 12）：按账本类型和角色查矩阵，纯函数。
 *
 * <p>个人账本和示例账本只有所有者可以访问（GR-02；示例账本的所有者也是 {@code OWNER}，设计 1.3 节）， 家庭账本按成员的角色。 矩阵里标“不适用”的格子按含义取值（设计
 * 1.3 节）：增改成员档案对个人账本是 {@code false}（没有成员档案）， 修改账本设置对个人账本的所有者是 {@code true}（FS-SET-01）。领域层不依赖
 * Spring，由 config/DomainConfig 装配成 bean（全局约束的分层一节）。
 */
public class PermissionMatrixDomainService {

  /**
   * 判定这个账本类型上的这个角色能不能做这个操作（GR-05）。
   *
   * <p>角色为空、类型为空或权限为空都是 {@code false}：没有角色就什么也做不了。
   */
  public boolean allows(LedgerType type, LedgerRole role, LedgerPermission permission) {
    if (type == null || role == null || permission == null) {
      return false;
    }
    if (type != LedgerType.FAMILY) {
      return role == LedgerRole.OWNER && personalOwnerMay(permission);
    }
    if (role == LedgerRole.OWNER || role == LedgerRole.ADMIN) {
      return true; // 矩阵里家庭账本管理员的一列全是可以（GR-05）
    }
    if (role == LedgerRole.MEMBER) {
      return familyMemberMay(permission);
    }
    return familyReadOnlyMay(permission); // 剩下的只有 READ_ONLY
  }

  /** 个人账本的所有者：除增改成员档案外都可以（GR-05 的“个人账本”一列）。 */
  private static boolean personalOwnerMay(LedgerPermission permission) {
    return switch (permission) {
      case MANAGE_MEMBER_PROFILE -> false; // 个人账本没有成员档案（设计 1.3 节）
      default -> true;
    };
  }

  /** 家庭账本的成员：除修改账本设置外都可以（GR-05 的“成员”一列）。 */
  private static boolean familyMemberMay(LedgerPermission permission) {
    return switch (permission) {
      case MANAGE_LEDGER_SETTINGS -> false;
      default -> true;
    };
  }

  /** 家庭账本的只读成员：只有读取和查看报表（GR-05 的“只读成员”一列）。 */
  private static boolean familyReadOnlyMay(LedgerPermission permission) {
    return switch (permission) {
      case READ, VIEW_REPORT -> true;
      default -> false;
    };
  }
}
