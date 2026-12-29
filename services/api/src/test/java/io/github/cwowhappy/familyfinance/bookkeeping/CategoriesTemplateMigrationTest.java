package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 分类到预置行的链接（{@code categories.template_id}，迁移 V0019）。用例是 FX-D06，见
 * features/F-005-multi-currency/test-cases/外币记账.md 第 2 章（需求 25、补充说明第 21 条；决策 18；设计 1.4.2、3.1 节）。
 *
 * <p>回填只能在“迁移之前就有行”的库上验：照 {@code TransactionsMultiCurrencyMigrationTest} 的做法在同一个 Testcontainers
 * 的库上建一个临时的 schema，用 Flyway 的程序化接口先跑到 V0018、插老样子的行、再跑到最新， 不碰 Spring 上下文用的 public
 * schema。“新建账本复制时写入”和外键的核对插在 public schema，行记着账本的标识，用例结束后清掉。
 */
@IntegrationTest
class CategoriesTemplateMigrationTest extends AbstractIntegrationTest {

  /** 预置行“汇兑收益”的固定标识（V0007，设计 1.4.2 节），回填按 (type, name) 认回它。 */
  private static final String EXCHANGE_GAIN_TEMPLATE_ID = "00000000-0000-0000-0000-000000000023";

  /** 预置行“手续费”的固定标识（V0007）：系统代建的手续费行按它找分类（决策 18）。 */
  private static final String FEE_TEMPLATE_ID = "00000000-0000-0000-0000-000000000040";

  /** 底子的时刻：直接插的行的 created_at、updated_at 都用它（不取当前时间，全局约束的“时间”一条）。 */
  private static final OffsetDateTime T0 =
      OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC);

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private DataSource dataSource;

  @Autowired private TestAccounts testAccounts;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionTemplate transactions;

  /** 用例在 public schema 里造过的账本：{@code @AfterEach} 按它清行（用例之间互不依赖）。 */
  private final List<UUID> createdLedgers = new ArrayList<>();

  @AfterEach
  void cleanUpRowsCreatedByTests() {
    for (UUID ledgerId : createdLedgers) {
      // 启用的币种在从表 ledger_currencies 里，先删它再删账本（fk_ledger_currencies_ledger_id 不级联）
      jdbcTemplate.update("DELETE FROM categories WHERE ledger_id = ?::uuid", ledgerId.toString());
      jdbcTemplate.update(
          "DELETE FROM ledger_currencies WHERE ledger_id = ?::uuid", ledgerId.toString());
      jdbcTemplate.update("DELETE FROM ledgers WHERE id = ?::uuid", ledgerId.toString());
    }
    createdLedgers.clear();
  }

  @Test
  @DisplayName("已有的分类按 (type, name) 回填了 template_id，改过名和自建的留空（FX-D06）")
  void backfillsByTypeAndNameAndLeavesRenamedBlank() {
    // FX-D06（决策 18；设计 3.1 节）：回填按 (type, name) 认回从预置行复制来还没改名的；
    // 改过名的认不出来（由运行时“先按链接、再按名字、再补建”兜住），用户自建的不是从预置行来的、也留空
    String schema = "fx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    try {
      Flyway.configure()
          .dataSource(dataSource)
          .locations("classpath:db/migration")
          .schemas(schema)
          .defaultSchema(schema)
          .target("0018")
          .load()
          .migrate();
      UUID userId = UUID.randomUUID();
      UUID ledgerId = UUID.randomUUID();
      UUID gainId = UUID.randomUUID();
      UUID renamedFeeId = UUID.randomUUID();
      UUID selfMadeId = UUID.randomUUID();
      insertTempUser(schema, userId);
      insertTempLedger(schema, ledgerId, userId);
      // 三行分类：从预置行复制来还没改名的“汇兑收益”（INCOME）、复制来已改名的“银行手续费”（EXPENSE，原“手续费”）、用户自己建的
      insertTempCategory(schema, gainId, ledgerId, "INCOME", "汇兑收益", true);
      insertTempCategory(schema, renamedFeeId, ledgerId, "EXPENSE", "银行手续费", true);
      insertTempCategory(schema, selfMadeId, ledgerId, "EXPENSE", "自己建的分类", false);

      Flyway.configure()
          .dataSource(dataSource)
          .locations("classpath:db/migration")
          .schemas(schema)
          .defaultSchema(schema)
          .load()
          .migrate();

      Map<String, Object> gain = queryTemplateIdById(schema, gainId);
      assertThat(String.valueOf(gain.get("template_id")))
          .as("还没改名的“汇兑收益”按 (type, name) 回填了预置行的标识")
          .isEqualTo(EXCHANGE_GAIN_TEMPLATE_ID);
      Map<String, Object> renamedFee = queryTemplateIdById(schema, renamedFeeId);
      assertThat(renamedFee.get("template_id")).as("改过名的“银行手续费”认不出来，template_id 留空").isNull();
      Map<String, Object> selfMade = queryTemplateIdById(schema, selfMadeId);
      assertThat(selfMade.get("template_id")).as("用户自己建的分类不是从预置行来的，template_id 留空").isNull();
    } finally {
      // 临时 schema 用完就删（with CASCADE，里面的表都跟着走），不碰 Spring 上下文用的 public schema
      jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  @DisplayName("新建账本复制预置分类时写入 template_id，53 行都有（FX-D06）")
  void copiedPresetCategoriesCarryTemplateId() {
    // FX-D06（设计 1.4.2 节）：Category.copyOfTemplate 复制时写入预置行的标识——
    // 夹具建个人账本走的就是复制这条链路（BR-09）；实体映射的往返经真实的仓储读回
    TestAccounts.TestAccount account = testAccounts.create("fxt" + randomSuffix());
    createdLedgers.add(account.ledgerId());

    List<Category> copied = categoryRepository.findAllByLedgerId(account.ledgerId());

    assertThat(copied).hasSize(53);
    assertThat(copied)
        .as("复制出的 53 行预置分类每一行都带着预置行的标识")
        .allSatisfy(category -> assertThat(category.getTemplateId()).isPresent());
    // 系统代建的手续费行按“手续费”这行的链接找（决策 18）：它的 template_id 是 V0007 的固定值
    Category fee =
        copied.stream()
            .filter(category -> category.getName().equals("手续费"))
            .findFirst()
            .orElseThrow();
    assertThat(fee.getTemplateId()).hasValue(UUID.fromString(FEE_TEMPLATE_ID));
    // 按链接和按 (type, name) 的两个查询都能找回它（PresetCategoryLocator 的两条路）
    assertThat(
            categoryRepository.findByLedgerIdAndTemplateId(
                account.ledgerId(), fee.getTemplateId().orElseThrow()))
        .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(fee.getId()));
    assertThat(
            categoryRepository.findTopLevelByLedgerIdAndTypeAndName(
                account.ledgerId(), CategoryType.EXPENSE, "手续费"))
        .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(fee.getId()));
  }

  @Test
  @DisplayName("template_id 指向不存在的预置行被外键 fk_categories_template 拒绝（FX-D06）")
  void foreignKeyRejectsUnknownTemplate() {
    // FX-D06（设计 3.1 节）：fk_categories_template 到 category_templates；用 TransactionTemplate 包住，
    // 违例抛出后事务回滚，连接还能继续
    UUID ledgerId = newLedger();
    createdLedgers.add(ledgerId);

    assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbcTemplate.update(
                    """
                    INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
                        is_passive_income, is_principal_flow, is_preset, status, sort_order,
                        template_id, created_by, created_at, updated_at)
                    VALUES (?::uuid, ?::uuid, 'EXPENSE', NULL, '坏链接', NULL, false, false, false,
                        'ACTIVE', 1, ?::uuid, NULL, ?, ?)
                    """,
                    UUID.randomUUID().toString(),
                    ledgerId.toString(),
                    UUID.randomUUID().toString(),
                    T0,
                    T0)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_categories_template");
    // 事务能继续：回滚之后再查一次库不受影响
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM categories WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    assertThat(count).isZero();
  }

  // ---------------------------------------------------------------- 造数的辅助

  /** 造一个用户和一本个人账本（照 CategoriesMigrationTest 的 SQL），返回账本的标识。 */
  private UUID newLedger() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "fxt" + randomSuffix(),
        T0,
        T0);
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '模板链接用账本', 'default', 'CNY', 'ACTIVE', NULL, ?::uuid, NULL, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        T0,
        T0);
    return ledgerId;
  }

  /** 在临时 schema 里插一行用户（账本的归属要过 ck_ledgers_owner_or_family）。 */
  private void insertTempUser(String schema, UUID userId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".users (id, username, password_hash, nickname, status,"
            + " is_password_change_required, failed_login_count, created_at, updated_at)"
            + " VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)",
        userId.toString(),
        "fxt" + randomSuffix(),
        T0,
        T0);
  }

  private void insertTempLedger(String schema, UUID ledgerId, UUID ownerUserId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".ledgers (id, type, name, icon, base_currency, status,"
            + " family_id, owner_user_id, created_by, created_at, updated_at)"
            + " VALUES (?::uuid, 'PERSONAL', '模板链接用账本', 'default', 'CNY', 'ACTIVE', NULL, ?::uuid, NULL, ?, ?)",
        ledgerId.toString(),
        ownerUserId.toString(),
        T0,
        T0);
  }

  /** 在临时 schema 里插一行一级分类（V0018 时的列形状，没有 template_id）。 */
  private void insertTempCategory(
      String schema, UUID id, UUID ledgerId, String type, String name, boolean preset) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".categories (id, ledger_id, type, parent_id, name, icon,"
            + " is_passive_income, is_principal_flow, is_preset, status, sort_order,"
            + " created_by, created_at, updated_at)"
            + " VALUES (?::uuid, ?::uuid, ?, NULL, ?, NULL, false, false, ?, 'ACTIVE', 1, NULL, ?, ?)",
        id.toString(),
        ledgerId.toString(),
        type,
        name,
        preset,
        T0,
        T0);
  }

  /** 读临时 schema 里一行分类的 template_id，按标识查。 */
  private Map<String, Object> queryTemplateIdById(String schema, UUID id) {
    return jdbcTemplate.queryForMap(
        "SELECT template_id FROM " + schema + ".categories WHERE id = ?::uuid", id.toString());
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
