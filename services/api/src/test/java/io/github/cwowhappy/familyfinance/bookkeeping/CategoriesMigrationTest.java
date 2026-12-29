package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategorySetupService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 分类表 {@code categories}（迁移 V0008）、迁移的总体情况和预置分类复制这条链路。 用例是 LGR-D05、LGR-D06、LGR-D07、LGR-D10、ACC-D08
 * 和 ACC-D11 的 {@code categories} 索引部分，见 test-cases/个人账本.md 和 test-cases/账号安全.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class CategoriesMigrationTest extends AbstractIntegrationTest {

  @Autowired private TestAccounts testAccounts;

  @Autowired private CategorySetupService categorySetupService;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("父分类不能跨账本：复合外键拒绝，同账本内的可以")
  void parentMustBeInSameLedger() {
    // LGR-D05（BR-08；数据库规范 3.3 第 3 条的复合外键）
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID parentInP = UUID.randomUUID();
    UUID parentInQ = UUID.randomUUID();
    insertCategory(parentInP, ledgerP, "INCOME", null, "工资收入", false);
    insertCategory(parentInQ, ledgerQ, "INCOME", null, "工资收入", false);

    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerQ, "INCOME", parentInP, "奖金与津贴", false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_categories_parent_id_ledger_id");
    assertThatCode(
            () -> insertCategory(UUID.randomUUID(), ledgerQ, "INCOME", parentInQ, "奖金与津贴", false))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("同一账本、同一类型、同一父分类下不重名：另一个父分类下、另一个账本下同名可以")
  void nameIsUniqueWithinLedgerTypeAndParent() {
    // LGR-D06（设计 3.2 节的带 COALESCE 的唯一索引 ux_categories_ledger_id_type_parent_id_name）
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    UUID otherParent = UUID.randomUUID();
    insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", null, "餐饮", false);
    insertCategory(otherParent, ledgerP, "EXPENSE", null, "居住", false);

    // 同一账本、同一类型、同一父分类（都是一级）下重名被拒绝
    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", null, "餐饮", false))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_categories_ledger_id_type_parent_id_name");
    // 另一个父分类下同名可以
    assertThatCode(
            () -> insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", otherParent, "餐饮", false))
        .doesNotThrowAnyException();
    // 另一个账本下同名可以
    assertThatCode(() -> insertCategory(UUID.randomUUID(), ledgerQ, "EXPENSE", null, "餐饮", false))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("支出分类不能标被动收入")
  void passiveIncomeOnlyForIncome() {
    // LGR-D07（设计 3.2 节的 CHECK 约束 ck_categories_passive_income_type）
    UUID ledgerId = newLedger();

    assertThatThrownBy(
            () -> insertCategory(UUID.randomUUID(), ledgerId, "EXPENSE", null, "坏账损失", true))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_categories_passive_income_type");
    assertThatCode(() -> insertCategory(UUID.randomUUID(), ledgerId, "INCOME", null, "利息收入", true))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("外键列都有索引：categories 的索引和设计 3.2 节一致")
  void foreignKeyColumnsAreIndexed() {
    // 数据库规范 6.1：外键的列要有索引。ledger_id 由 ix_categories_ledger_id 覆盖，复合外键
    // (parent_id, ledger_id) 由 ix_categories_parent_id_ledger_id 覆盖（按父分类查子分类也用它），
    // created_by 由 ix_categories_created_by 覆盖；template_id 由 ix_categories_template_id 覆盖
    // （F-005 的 V0019：系统代建的行按链接找分类）；UNIQUE (id, ledger_id) 是复合外键的引用目标
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()"
                + " AND tablename = 'categories'");
    Set<String> indexes = new HashSet<>();
    for (Map<String, Object> row : rows) {
      indexes.add(String.valueOf(row.get("indexname")));
    }

    assertThat(indexes)
        .containsExactlyInAnyOrder(
            "categories_pkey",
            "ux_categories_id_ledger_id",
            "ix_categories_ledger_id",
            "ix_categories_parent_id_ledger_id",
            "ix_categories_created_by",
            "ix_categories_template_id",
            "ux_categories_ledger_id_type_parent_id_name");
  }

  @Test
  @DisplayName("删掉被引用的行被外键拒绝：被账本引用的币种、有会话的用户")
  void deletingReferencedRowsIsRefused() {
    // LGR-D10（数据库规范 3.2 第 2 条：默认不级联删除）
    // 被账本引用的币种删不掉：单独造一个用户和账本引用 CNY，不影响下面有会话的用户
    UUID ledgerUserId = newUserWithoutSession();
    insertLedger(UUID.randomUUID(), ledgerUserId);
    assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM currencies WHERE code = 'CNY'"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_ledgers_base_currency");

    // 有会话的用户删不掉（不级联删除）
    TestAccounts.TestAccount account = testAccounts.create("del" + randomSuffix());
    // Task 9 起 TestAccounts 会给账号顺带建个人账本（含启用的币种和复制的预置分类）；先删掉这些，
    // 用户删除时剩下的引用里只有会话这一条外键，断言才落在它上面
    jdbcTemplate.update(
        "DELETE FROM categories WHERE ledger_id IN"
            + " (SELECT id FROM ledgers WHERE owner_user_id = ?::uuid)",
        account.userId().toString());
    jdbcTemplate.update(
        "DELETE FROM ledger_currencies WHERE ledger_id IN"
            + " (SELECT id FROM ledgers WHERE owner_user_id = ?::uuid)",
        account.userId().toString());
    jdbcTemplate.update(
        "DELETE FROM ledgers WHERE owner_user_id = ?::uuid", account.userId().toString());
    assertThatThrownBy(() ->
            jdbcTemplate.update(
                "DELETE FROM users WHERE id = ?::uuid", account.userId().toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_sessions_user_id");
  }

  @Test
  @DisplayName("预置分类经真实的仓储复制保存后读回：53 行，字段一致，按类型和排序")
  void repositoryRoundTripsCopiedCategories() {
    // 复制这条链路（BR-09 的第 2 步）在真实的表上走一遍：服务的批量写入、主键由应用赋值的 persist/merge、
    // 读回的排序。也顺带覆盖了聚合“是否已保存”标记的两个分支（插入和更新）
    UUID ledgerId = newLedger();
    categorySetupService.copyPresetCategories(ledgerId, Instant.now());

    List<Category> copied = categoryRepository.findAllByLedgerId(ledgerId);
    assertThat(copied).hasSize(53);
    assertThat(copied)
        .isSortedAccordingTo(
            Comparator.comparing(Category::getType).thenComparingInt(Category::getSortOrder));
    assertThat(copied.get(0).getType()).isEqualTo(CategoryType.INCOME);
    assertThat(copied.get(0).getName()).isEqualTo("工资收入");
    assertThat(copied.get(52).getType()).isEqualTo(CategoryType.EXPENSE);
    assertThat(copied.get(52).getName()).isEqualTo("其他支出");
    assertThat(copied)
        .allSatisfy(category -> {
          assertThat(category.getLedgerId()).isEqualTo(ledgerId);
          assertThat(category.getParentId()).isEmpty();
          assertThat(category.getIcon()).isEmpty();
          assertThat(category.isPreset()).isTrue();
          assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
          assertThat(category.getCreatedBy()).isEmpty();
          assertThat(category.getCreatedAt()).isNotNull();
        });

    // 已经保存过的再保存走更新：返回受管副本，标识不变，不再当成新的
    List<Category> resaved = categoryRepository.saveAll(List.of(copied.get(0)));
    assertThat(resaved).hasSize(1);
    assertThat(resaved.get(0).getId()).isEqualTo(copied.get(0).getId());
    assertThat(resaved.get(0).isNew()).isFalse();
  }

  @Test
  @DisplayName("迁移按顺序全部成功：flyway_schema_history 里 1 到 8 都成功")
  void allMigrationsApplyInOrder() {
    // ACC-D08（数据库规范第 5 章）。正式迁移 V0001 到 V0008 都在且都成功；
    // 集成测试还加载只在测试里用的迁移（db/migration/test 的 V9001），不在这次的断言里
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT version, success FROM flyway_schema_history WHERE version IN"
                + " ('0001', '0002', '0003', '0004', '0005', '0006', '0007', '0008')"
                + " ORDER BY installed_rank");

    assertThat(rows).hasSize(8);
    assertThat(rows.stream().map(row -> String.valueOf(row.get("version"))))
        .containsExactly("0001", "0002", "0003", "0004", "0005", "0006", "0007", "0008");
    assertThat(rows).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(Boolean.TRUE));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = false", Integer.class))
        .isZero();
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = newUserWithoutSession();
    UUID ledgerId = UUID.randomUUID();
    insertLedger(ledgerId, userId);
    return ledgerId;
  }

  /** 直接造一个用户（不建会话，会话留给用例自己控制），返回标识。 */
  private UUID newUserWithoutSession() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "cat" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行个人账本，列的取值和迁移的约束对应；本位币是人民币，创建时间用当前时刻。 */
  private void insertLedger(UUID id, UUID ownerUserId) {
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '测试账本', 'default', 'CNY', 'ACTIVE',
            NULL, ?::uuid, ?::uuid, ?, ?)
        """,
        id.toString(),
        ownerUserId.toString(),
        ownerUserId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行分类：一级或某个父分类之下，列的取值和迁移的约束对应。 */
  private void insertCategory(
      UUID id, UUID ledgerId, String type, UUID parentId, String name, boolean passiveIncome) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?::uuid, ?, NULL, ?, false, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        parentId == null ? null : parentId.toString(),
        name,
        passiveIncome,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
