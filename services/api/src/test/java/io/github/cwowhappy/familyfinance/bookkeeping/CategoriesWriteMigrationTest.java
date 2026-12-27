package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 分类表 {@code categories} 的写入约束（迁移 V0008 已建，这次不改结构）：唯一索引、复合外键和 CHECK 在真实的数据库上验证。 用例是
 * CAT-D02、CAT-D03、CAT-D04，见 test-cases/分类与标签.md。
 *
 * <p>直接用 JDBC 插行来验（照 {@code CategoriesMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）； 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class CategoriesWriteMigrationTest extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("同一账本、同一类型、同一父分类下不重名：已隐藏的也互斥，一级（parent_id 为空）之间也互斥（CAT-D02）")
  void nameIsUniqueWithinLedgerTypeAndParent() {
    // CAT-D02（需求补充说明第 13 条）：唯一索引 ux_categories_ledger_id_type_parent_id_name，不分状态；
    // 一级分类的 parent_id 为空，索引里用 COALESCE 归到全零的标识上，所以一级同名之间也互斥
    UUID ledgerP = newLedger();
    UUID hiddenPet = UUID.randomUUID();
    insertCategory(hiddenPet, ledgerP, "EXPENSE", null, "宠物", "HIDDEN");

    // 已隐藏的 宠物 仍占用名称：同一账本、同一类型、同为一级（parent_id 都为空）再插同名被拒绝
    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", null, "宠物", "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_categories_ledger_id_type_parent_id_name");

    UUID dining = UUID.randomUUID();
    insertCategory(dining, ledgerP, "EXPENSE", null, "餐饮", "ACTIVE");
    UUID breakfast = UUID.randomUUID();
    insertCategory(breakfast, ledgerP, "EXPENSE", dining, "早餐", "ACTIVE");

    // 同一父分类下同名被拒绝
    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", dining, "早餐", "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_categories_ledger_id_type_parent_id_name");

    // 另一个父分类（一级对二级）下同名可以
    assertThatCode(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", null, "早餐", "ACTIVE"))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("父分类不能跨账本：parent_id 指向别的账本的分类被复合外键拒绝（CAT-D03）")
  void parentFromAnotherLedgerIsRejected() {
    // CAT-D03（BR-08；数据库规范 3.3）：复合外键 fk_categories_parent_id_ledger_id
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID parentInQ = UUID.randomUUID();
    insertCategory(parentInQ, ledgerQ, "INCOME", null, "兼职", "ACTIVE");

    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "INCOME", parentInQ, "外快", "ACTIVE"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_categories_parent_id_ledger_id");
    assertThatCode(
            () -> insertCategory(UUID.randomUUID(), ledgerQ, "INCOME", parentInQ, "奖金", "ACTIVE"))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("支出分类不能标被动收入：CHECK 约束拒绝，收入分类可以（CAT-D04）")
  void passiveIncomeOnlyForIncome() {
    // CAT-D04（验收 4）：CHECK 约束 ck_categories_passive_income_type
    UUID ledgerId = newLedger();

    assertThatThrownBy(() ->
            insertCategory(UUID.randomUUID(), ledgerId, "EXPENSE", null, "坏账损失", "ACTIVE", true))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_categories_passive_income_type");
    assertThatCode(() ->
            insertCategory(UUID.randomUUID(), ledgerId, "INCOME", null, "利息收入", "ACTIVE", true))
        .doesNotThrowAnyException();
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "catw" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '测试账本', 'default', 'CNY', 'ACTIVE',
            NULL, ?::uuid, ?::uuid, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        userId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return ledgerId;
  }

  /** 直接插一行分类：一级或某个父分类之下，列的取值和迁移的约束对应（不带被动收入标记时最后一个参数可省）。 状态照传入的值，预置标记为真，排序 1，创建人为空。 */
  private void insertCategory(
      UUID id, UUID ledgerId, String type, UUID parentId, String name, String status) {
    insertCategory(id, ledgerId, type, parentId, name, status, false);
  }

  private void insertCategory(
      UUID id,
      UUID ledgerId,
      String type,
      UUID parentId,
      String name,
      String status,
      boolean passiveIncome) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?::uuid, ?, NULL, ?, false, true, ?, 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        parentId == null ? null : parentId.toString(),
        name,
        passiveIncome,
        status,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
