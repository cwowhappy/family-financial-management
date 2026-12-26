package io.github.cwowhappy.familyfinance.ledger.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRole;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 权限矩阵的领域服务。用例是 LGR-U03（GR-05、GR-02；设计 1.3 节），见 test-cases/个人账本.md。 */
class PermissionMatrixDomainServiceTest {

  private final PermissionMatrixDomainService service = new PermissionMatrixDomainService();

  @ParameterizedTest(name = "{0} 的 {1} 给 {2}：{3}")
  @MethodSource("gr05Cells")
  @DisplayName("逐格等于 GR-05 的矩阵")
  void matchesGr05CellByCell(
      LedgerType type, LedgerRole role, LedgerPermission permission, boolean allowed) {
    // LGR-U03：矩阵的每一格一行，预期按 GR-05 逐格照抄
    assertThat(service.allows(type, role, permission)).isEqualTo(allowed);
  }

  /** GR-05 的矩阵逐格展开：列依次是个人账本的所有者、家庭账本的 OWNER 和 ADMIN、MEMBER、READ_ONLY。 */
  static Stream<Arguments> gr05Cells() {
    return Stream.of(
        // 读取
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.READ, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.READ, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.READ, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.READ, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.READ, true),
        // 记账
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.RECORD_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.RECORD_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.RECORD_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.RECORD_TRANSACTION, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.RECORD_TRANSACTION, false),
        // 修改、删除交易
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MODIFY_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MODIFY_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MODIFY_TRANSACTION, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MODIFY_TRANSACTION, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MODIFY_TRANSACTION, false),
        // 管理资金账户
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_ACCOUNT, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_ACCOUNT, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_ACCOUNT, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_ACCOUNT, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MANAGE_ACCOUNT, false),
        // 管理分类、标签
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_CATEGORY, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_CATEGORY, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_CATEGORY, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_CATEGORY, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MANAGE_CATEGORY, false),
        // 管理资产、借款、贷款、保单
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_ASSET, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_ASSET, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_ASSET, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_ASSET, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MANAGE_ASSET, false),
        // 管理周期账单、预算、收益计划
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_PLAN, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_PLAN, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_PLAN, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_PLAN, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MANAGE_PLAN, false),
        // 数据导入、导出
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.IMPORT_EXPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.IMPORT_EXPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.IMPORT_EXPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.IMPORT_EXPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.IMPORT_EXPORT, false),
        // 查看报表
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.VIEW_REPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.VIEW_REPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.VIEW_REPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.VIEW_REPORT, true),
        arguments(LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.VIEW_REPORT, true),
        // 增改成员档案：个人账本没有成员档案，“不适用”的格子按含义取 false（设计 1.3 节）
        arguments(
            LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_MEMBER_PROFILE, false),
        arguments(
            LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_MEMBER_PROFILE, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_MEMBER_PROFILE, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_MEMBER_PROFILE, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.READ_ONLY, LedgerPermission.MANAGE_MEMBER_PROFILE, false),
        // 修改账本设置：个人账本的所有者是 true（FS-SET-01）
        arguments(
            LedgerType.PERSONAL, LedgerRole.OWNER, LedgerPermission.MANAGE_LEDGER_SETTINGS, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.OWNER, LedgerPermission.MANAGE_LEDGER_SETTINGS, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.ADMIN, LedgerPermission.MANAGE_LEDGER_SETTINGS, true),
        arguments(
            LedgerType.FAMILY, LedgerRole.MEMBER, LedgerPermission.MANAGE_LEDGER_SETTINGS, false),
        arguments(
            LedgerType.FAMILY,
            LedgerRole.READ_ONLY,
            LedgerPermission.MANAGE_LEDGER_SETTINGS,
            false),
        // 示例账本的所有者也是 OWNER，取值照个人账本的所有者一列（设计 1.3 节；规格 13 的 SET-02、SET-R04）
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.READ, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.RECORD_TRANSACTION, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MODIFY_TRANSACTION, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_ACCOUNT, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_CATEGORY, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_ASSET, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_PLAN, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.IMPORT_EXPORT, true),
        arguments(LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.VIEW_REPORT, true),
        arguments(
            LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_MEMBER_PROFILE, false),
        arguments(
            LedgerType.SAMPLE, LedgerRole.OWNER, LedgerPermission.MANAGE_LEDGER_SETTINGS, true),
        // 类型为空、权限为空：一律不可以（和角色为空同一口径）
        arguments(null, LedgerRole.OWNER, LedgerPermission.READ, false),
        arguments(LedgerType.PERSONAL, LedgerRole.OWNER, null, false));
  }

  @ParameterizedTest(name = "{0} 的 {1}")
  @MethodSource("typesAndRolesOtherThanOwner")
  @DisplayName("个人账本和示例账本对别的角色一律不可以（GR-02）")
  void personalLedgerIsClosedToEveryOtherRole(LedgerType type, LedgerRole role) {
    for (LedgerPermission permission : LedgerPermission.values()) {
      assertThat(service.allows(type, role, permission)).isFalse();
    }
  }

  /** 个人账本和示例账本（示例账本的所有者也是 OWNER，设计 1.3 节）：OWNER 之外的每个角色各一行，全部权限都不可以。 */
  static Stream<Arguments> typesAndRolesOtherThanOwner() {
    return Stream.of(
        arguments(LedgerType.PERSONAL, LedgerRole.ADMIN),
        arguments(LedgerType.PERSONAL, LedgerRole.MEMBER),
        arguments(LedgerType.PERSONAL, LedgerRole.READ_ONLY),
        arguments(LedgerType.PERSONAL, (Object) null),
        arguments(LedgerType.SAMPLE, LedgerRole.ADMIN),
        arguments(LedgerType.SAMPLE, LedgerRole.MEMBER),
        arguments(LedgerType.SAMPLE, LedgerRole.READ_ONLY),
        arguments(LedgerType.SAMPLE, (Object) null));
  }

  @Test
  @DisplayName("角色为空时一律不可以")
  void nullRoleNeverAllows() {
    // LGR-U03：角色为空时全部 false
    for (LedgerType type : LedgerType.values()) {
      for (LedgerPermission permission : LedgerPermission.values()) {
        assertThat(service.allows(type, null, permission)).isFalse();
      }
    }
  }
}
